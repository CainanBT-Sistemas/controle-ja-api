package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.dtos.responses.TransactionPageResponse.Summary;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class TransactionStatementRepository {
    private static final String COUNTERPART = """
            SELECT p.id, p.account_id
            FROM transactions p
            WHERE p.user_id = t.user_id AND p.deleted_at IS NULL
              AND ((t.type = 'TRANSFERENCIA_ENTRADA' AND p.type = 'TRANSFERENCIA_SAIDA'
                    AND p.id = t.parent_transaction_id)
                OR (t.type = 'TRANSFERENCIA_SAIDA' AND p.type = 'TRANSFERENCIA_ENTRADA'
                    AND p.parent_transaction_id = t.id))
            ORDER BY p.created_at DESC, p.id DESC
            LIMIT 1
            """;

    // The saved expiration selects invoices for the legacy period. The canonical date orders them.
    private static final String FILTERED = """
            WITH invoice_cycles AS (
                SELECT i.*, c.name AS card_name, c.account_id, c.best_day,
                       make_date(i.year, i.month, 1) AS month_start
                FROM invoicess i JOIN credit_cards c ON c.id = i.credit_card_id AND c.user_id = i.user_id
                WHERE i.user_id = :userId AND i.deleted_at IS NULL
                  AND i.amount > 0 AND i.expiration_date BETWEEN :start AND :end
            ), invoice_dates AS (
                SELECT invoice_cycles.*,
                       month_start + CASE
                           WHEN best_day < 1 THEN extract(day FROM month_start + interval '1 month - 1 day')::int - 1
                           ELSE least(best_day, extract(day FROM month_start + interval '1 month - 1 day')::int) - 1
                       END AS due_date
                FROM invoice_cycles
            ), statement_rows AS (
                SELECT t.id, 1 AS source_rank, t.date AS effective_date, t.created_at,
                       t.name, t.type, t.amount, t.category_id, t.account_id,
                       pair.account_id AS counterpart_account_id,
                       CASE WHEN t.parent_transaction_id IS NULL THEN t.track_item_receipts
                            ELSE parent.track_item_receipts END AS tracks_receipts
                FROM transactions t
                JOIN accounts a ON a.id = t.account_id AND a.user_id = t.user_id
                LEFT JOIN transactions parent ON parent.id = t.parent_transaction_id AND parent.user_id = t.user_id
                LEFT JOIN LATERAL (
            """ + COUNTERPART + """
                ) pair ON :accounts <> ''
                WHERE t.user_id = :userId AND t.deleted_at IS NULL AND a.type <> 'CREDIT_CARD'
                  AND t.date BETWEEN :start AND :end

                UNION ALL

                SELECT id, 0, (extract(epoch FROM (
                           (due_date + CASE extract(isodow FROM due_date) WHEN 6 THEN 2 WHEN 7 THEN 1 ELSE 0 END)
                           ::timestamp AT TIME ZONE 'America/Sao_Paulo')) * 1000)::bigint,
                       created_at, 'Fatura ' || card_name || ' - ' ||
                       (string_to_array(:invoiceMonths, ','))[month], 'DESPESA', amount,
                       NULL, account_id, NULL, false
                FROM invoice_dates
            ), filtered AS (
                SELECT * FROM statement_rows
                WHERE (:q = '' OR strpos(lower(name), lower(:q)) > 0)
                  AND (:type = '' OR type = :type)
                  AND (:categories = '' OR category_id IS NULL
                       OR category_id = ANY(string_to_array(:categories, ',')::uuid[]))
                  AND (:accounts = '' OR account_id = ANY(string_to_array(:accounts, ',')::uuid[])
                       OR counterpart_account_id = ANY(string_to_array(:accounts, ',')::uuid[]))
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public TransactionStatementRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Key(long date, int sourceRank, long createdAt, UUID id) {
        public boolean invoice() {
            return sourceRank == 0;
        }
    }

    public List<Key> page(MapSqlParameterSource filters, Key after, int limit) {
        String boundary = "";
        if (after != null) {
            boundary = """
                    WHERE (effective_date, source_rank, created_at, id) <
                          (:afterDate, :afterSource, :afterCreated, :afterId)
                    """;
            filters.addValue("afterDate", after.date()).addValue("afterSource", after.sourceRank())
                    .addValue("afterCreated", after.createdAt()).addValue("afterId", after.id());
        }
        return jdbc.query(FILTERED + "SELECT effective_date, source_rank, created_at, id FROM filtered " + boundary + """
                ORDER BY effective_date DESC, source_rank DESC, created_at DESC, id DESC
                LIMIT :limit
                """, filters.addValue("limit", limit), (rs, row) -> new Key(
                rs.getLong("effective_date"), rs.getInt("source_rank"), rs.getLong("created_at"),
                rs.getObject("id", UUID.class)));
    }

    public Summary summarize(MapSqlParameterSource filters) {
        return jdbc.queryForObject(FILTERED + """
                SELECT coalesce(sum(amount) FILTER (
                           WHERE (type = 'RECEITA' AND tracks_receipts IS NOT TRUE)
                                  OR type = 'TRANSFERENCIA_ENTRADA'), 0) AS income,
                       coalesce(sum(amount) FILTER (
                           WHERE type IN ('DESPESA', 'PAGAMENTO_FATURA', 'TRANSFERENCIA', 'TRANSFERENCIA_SAIDA')), 0) AS expense
                FROM filtered
                """, filters, (rs, row) -> {
            var income = rs.getBigDecimal("income");
            var expense = rs.getBigDecimal("expense");
            return new Summary(income, expense, income.subtract(expense));
        });
    }

    public Optional<UUID> counterpartId(UUID userId, UUID id) {
        return jdbc.query("""
                SELECT pair.id FROM transactions t
                JOIN LATERAL (
                """ + COUNTERPART + """
                ) pair ON true
                WHERE t.user_id = :userId AND t.id = :id AND t.deleted_at IS NULL
                """, new MapSqlParameterSource("id", id).addValue("userId", userId),
                (rs, row) -> rs.getObject("id", UUID.class)).stream().findFirst();
    }
}
