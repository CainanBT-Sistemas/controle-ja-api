package com.cainanbt.softwares.controleja.services.impl;

import com.cainanbt.softwares.controleja.dtos.responses.TransactionPageResponse;
import com.cainanbt.softwares.controleja.dtos.responses.TransactionResponseDTO;
import com.cainanbt.softwares.controleja.entities.Invoices;
import com.cainanbt.softwares.controleja.entities.Transactions;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.exceptions.models.EntityNotFoundException;
import com.cainanbt.softwares.controleja.repositories.InvoicesRepository;
import com.cainanbt.softwares.controleja.repositories.TransactionRepository;
import com.cainanbt.softwares.controleja.repositories.TransactionStatementRepository;
import com.cainanbt.softwares.controleja.repositories.TransactionStatementRepository.Key;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Month;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class TransactionPageService {
    private static final String INVOICE_MONTHS = Arrays.stream(Month.values())
            .map(TransactionServiceImpl::statementInvoiceMonth)
            .collect(Collectors.joining(","));

    private final TransactionStatementRepository statement;
    private final TransactionRepository transactions;
    private final InvoicesRepository invoices;
    private final TransactionServiceImpl transactionService;
    private final SecretKeySpec cursorSecret;

    public TransactionPageService(TransactionStatementRepository statement, TransactionRepository transactions,
                                  InvoicesRepository invoices, TransactionServiceImpl transactionService,
                                  @Value("${app.config.jwt.secret}") String secret) {
        this.statement = statement;
        this.transactions = transactions;
        this.invoices = invoices;
        this.transactionService = transactionService;
        this.cursorSecret = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public TransactionPageResponse page(long start, long end, int limit, String cursor, String q,
                                        TransactionType type, List<UUID> categoryIds, List<UUID> accountIds) {
        if (start > end || limit < 1 || limit > 100) {
            throw badRequest("Informe um período válido e um limite entre 1 e 100.");
        }
        UUID userId = SecurityContextUtils.getCurrentUser().getId();
        String search = q == null ? "" : q.toLowerCase(Locale.ROOT);
        String categories = normalizeIds(categoryIds);
        String accounts = normalizeIds(accountIds);
        String typeName = type == null ? "" : type.name();
        String scope = userId + "|" + start + "|" + end + "|" + typeName + "|" + categories + "|" + accounts + "|" + search;
        Key after = cursor == null ? null : decodeCursor(cursor, scope);
        var params = new MapSqlParameterSource("userId", userId)
                .addValue("start", start).addValue("end", end).addValue("q", search)
                .addValue("type", typeName).addValue("categories", categories)
                .addValue("accounts", accounts).addValue("invoiceMonths", INVOICE_MONTHS);

        List<Key> keys = statement.page(params, after, limit + 1);
        boolean hasMore = keys.size() > limit;
        List<Key> visible = hasMore ? keys.subList(0, limit) : keys;
        var transactionRows = transactions.findAllById(visible.stream()
                        .filter(key -> !key.invoice()).map(Key::id).toList()).stream()
                .collect(Collectors.toMap(Transactions::getId, Function.identity()));
        var invoiceRows = invoices.findAllById(visible.stream()
                        .filter(Key::invoice).map(Key::id).toList()).stream()
                .collect(Collectors.toMap(Invoices::getId, Function.identity()));
        List<TransactionResponseDTO> items = visible.stream()
                .map(key -> key.invoice()
                        ? transactionService.toStatementInvoice(invoiceRows.get(key.id()), key.date())
                        : transactionService.toBasicDTOWithSeriesInfo(transactionRows.get(key.id())))
                .toList();
        String next = hasMore ? encodeCursor(visible.get(visible.size() - 1), scope) : null;
        return new TransactionPageResponse(items, next, after == null ? statement.summarize(params) : null);
    }

    public TransactionResponseDTO counterpart(UUID id) {
        UUID userId = SecurityContextUtils.getCurrentUser().getId();
        UUID counterpartId = statement.counterpartId(userId, id).orElseThrow(() ->
                new EntityNotFoundException(ConstsMessages.ERROR_TITLE, ConstsMessages.TRANSACTION_NOT_FOUND));
        return transactionService.findByIdDTO(counterpartId);
    }

    private String encodeCursor(Key key, String scope) {
        String payload = "1:" + key.date() + ":" + key.sourceRank() + ":" + key.createdAt() + ":" + key.id();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))
                + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(sign(payload, scope));
    }

    private Key decodeCursor(String cursor, String scope) {
        try {
            if (cursor.length() > 200) {
                throw new IllegalArgumentException();
            }
            String[] parts = cursor.split("\\.", -1);
            if (parts.length != 2) {
                throw new IllegalArgumentException();
            }
            var decoder = Base64.getUrlDecoder();
            String payload = new String(decoder.decode(parts[0]), StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(sign(payload, scope), decoder.decode(parts[1]))) {
                throw new IllegalArgumentException();
            }
            String[] fields = payload.split(":", -1);
            if (fields.length != 5 || !"1".equals(fields[0])) {
                throw new IllegalArgumentException();
            }
            return new Key(Long.parseLong(fields[1]), Integer.parseInt(fields[2]),
                    Long.parseLong(fields[3]), UUID.fromString(fields[4]));
        } catch (IllegalArgumentException ex) {
            throw badRequest("Cursor inválido para esta consulta.");
        }
    }

    private byte[] sign(String payload, String scope) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(cursorSecret);
            return mac.doFinal(("transactions/page|" + payload + "|" + scope).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Falha ao assinar cursor de transações.", ex);
        }
    }

    private static String normalizeIds(List<UUID> ids) {
        if (ids == null) {
            return "";
        }
        return ids.stream().filter(Objects::nonNull).map(UUID::toString).distinct().sorted()
                .collect(Collectors.joining(","));
    }

    private static BadRequestException badRequest(String message) {
        return new BadRequestException(ConstsMessages.ERROR_TITLE, message);
    }
}
