package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.entities.Invoices;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Consultas somente de leitura dos relatorios, sempre escopadas pelo usuario.
 */
public interface FinancialReportRepository extends org.springframework.data.repository.Repository<Transactions, UUID> {

    record Entry(Long date, TransactionType type, BigDecimal amount, UUID categoryId, String categoryName,
                 String categoryColor, String categoryType, UUID parentId, String parentName, String parentColor) {
    }

    record Pending(Long date, String name, TransactionType type, BigDecimal amount, BigDecimal appliedAmount,
                   Boolean trackItemReceipts) {
    }

    record Transfer(Long date, String name, BigDecimal amount, Boolean originInBalance, Boolean targetInBalance) {
    }

    String ENTRY = "SELECT new com.cainanbt.softwares.controleja.repositories.FinancialReportRepository$Entry(";
    String CATEGORY = "c.id, c.name, c.color, c.categoryType, p.id, p.name, p.color) ";

    /** Receitas e despesas pagas fora do cartao. */
    @Query(ENTRY + "t.date, t.type, t.amount, " + CATEGORY
            + "FROM Transactions t JOIN t.category c LEFT JOIN c.subCategory p JOIN t.account a "
            + "WHERE t.user.id = :userId AND t.paid = true AND t.date BETWEEN :start AND :end "
            + "AND a.type <> com.cainanbt.softwares.controleja.enums.AccountType.CREDIT_CARD "
            + "AND (t.type = com.cainanbt.softwares.controleja.enums.TransactionType.DESPESA "
            + "OR (t.type = com.cainanbt.softwares.controleja.enums.TransactionType.RECEITA AND t.trackItemReceipts = false))")
    List<Entry> findPaidEntries(@Param("userId") UUID userId, @Param("start") Long start, @Param("end") Long end);

    /** Parcelas de cartao (compras, estornos e descontos de adiantamento) pela data da parcela. */
    @Query(ENTRY + "i.date, t.type, i.amount, " + CATEGORY
            + "FROM InstallmentPlan i, Transactions t JOIN t.category c LEFT JOIN c.subCategory p "
            + "WHERE i.purchaseId = t.id AND i.user.id = :userId AND i.deletedAt IS NULL "
            + "AND t.type = com.cainanbt.softwares.controleja.enums.TransactionType.DESPESA "
            + "AND i.date BETWEEN :start AND :end")
    List<Entry> findInstallmentEntries(@Param("userId") UUID userId, @Param("start") Long start, @Param("end") Long end);

    @Query("SELECT new com.cainanbt.softwares.controleja.repositories.FinancialReportRepository$Pending("
            + "t.date, t.name, t.type, t.amount, t.itemReceiptsAppliedAmount, t.trackItemReceipts) "
            + "FROM Transactions t JOIN t.account a "
            + "WHERE t.user.id = :userId AND t.paid = false AND t.date <= :end AND a.calculateBalance = true "
            + "AND a.deletedAt IS NULL AND a.type <> com.cainanbt.softwares.controleja.enums.AccountType.CREDIT_CARD "
            + "AND t.type IN (com.cainanbt.softwares.controleja.enums.TransactionType.RECEITA, "
            + "com.cainanbt.softwares.controleja.enums.TransactionType.DESPESA)")
    List<Pending> findPending(@Param("userId") UUID userId, @Param("end") Long end);

    /** Somente transferencias; a entrada de pagamento de fatura tem outro tipo de origem. */
    @Query("SELECT new com.cainanbt.softwares.controleja.repositories.FinancialReportRepository$Transfer("
            + "o.date, o.name, o.amount, "
            + "CASE WHEN oa.calculateBalance = true AND oa.deletedAt IS NULL THEN true ELSE false END, "
            + "CASE WHEN ta.calculateBalance = true AND ta.deletedAt IS NULL THEN true ELSE false END) "
            + "FROM Transactions e JOIN e.parentTransaction o JOIN o.account oa JOIN e.account ta "
            + "WHERE o.user.id = :userId AND o.paid = false AND o.date <= :end "
            + "AND o.type = com.cainanbt.softwares.controleja.enums.TransactionType.TRANSFERENCIA_SAIDA "
            + "AND e.type = com.cainanbt.softwares.controleja.enums.TransactionType.TRANSFERENCIA_ENTRADA")
    List<Transfer> findPendingTransfers(@Param("userId") UUID userId, @Param("end") Long end);

    @Query("SELECT i FROM Invoices i JOIN FETCH i.creditCard c JOIN FETCH c.accounts "
            + "WHERE i.user.id = :userId AND i.paid = false AND i.amount > 0 AND i.deletedAt IS NULL")
    List<Invoices> findOpenInvoices(@Param("userId") UUID userId);

    /** Gasto variavel: pago fora do cartao, sem recorrencia, parcelamento ou reajuste. */
    @Query("SELECT COALESCE(SUM(t.amount), 0) FROM Transactions t JOIN t.account a JOIN t.category c "
            + "WHERE t.user.id = :userId AND t.paid = true AND t.date BETWEEN :start AND :end "
            + "AND t.type = com.cainanbt.softwares.controleja.enums.TransactionType.DESPESA "
            + "AND a.type <> com.cainanbt.softwares.controleja.enums.AccountType.CREDIT_CARD "
            + "AND t.fixed = false AND t.recurrenceRule IS NULL AND t.parentTransaction IS NULL "
            + "AND NOT EXISTS (SELECT k.id FROM Transactions k WHERE k.parentTransaction = t) "
            + "AND c.categoryType <> 'REAJUSTE_SALDO' AND c.name <> 'Reajuste de Saldo'")
    BigDecimal sumVariableExpenses(@Param("userId") UUID userId, @Param("start") Long start, @Param("end") Long end);

    /** Datas de receitas lancadas, pagas ou nao. */
    @Query("SELECT t.date FROM Transactions t JOIN t.account a JOIN t.category c "
            + "WHERE t.user.id = :userId AND t.date BETWEEN :start AND :end "
            + "AND t.type = com.cainanbt.softwares.controleja.enums.TransactionType.RECEITA "
            + "AND a.calculateBalance = true AND a.deletedAt IS NULL "
            + "AND c.categoryType <> 'REAJUSTE_SALDO' AND c.name <> 'Reajuste de Saldo'")
    List<Long> findIncomeDates(@Param("userId") UUID userId, @Param("start") Long start, @Param("end") Long end);
}
