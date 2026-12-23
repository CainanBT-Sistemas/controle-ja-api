package com.cainanbt.softwares.controleja.services.goals;

import com.cainanbt.softwares.controleja.enums.GoalStatus;
import com.cainanbt.softwares.controleja.enums.GoalType;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.repositories.FinancialReportRepository.Entry;
import com.cainanbt.softwares.controleja.repositories.GoalSpendingRepository.Installment;
import com.cainanbt.softwares.controleja.utils.DateUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public final class GoalCalculator {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal NEAR_PERCENT = BigDecimal.valueOf(80);

    private GoalCalculator() {
    }

    public static GoalStatus status(GoalType type, BigDecimal current, BigDecimal target) {
        if (type == GoalType.SAVINGS) {
            return current.compareTo(target) >= 0 ? GoalStatus.ACHIEVED : GoalStatus.OK;
        }
        if (current.compareTo(target) > 0) {
            return GoalStatus.EXCEEDED;
        }
        return current.multiply(HUNDRED).compareTo(target.multiply(NEAR_PERCENT)) >= 0 ? GoalStatus.NEAR : GoalStatus.OK;
    }

    public static BigDecimal percent(BigDecimal current, BigDecimal target) {
        return current.multiply(HUNDRED).divide(target, 2, RoundingMode.DOWN);
    }

    public static BigDecimal monthlyNeeded(BigDecimal current, BigDecimal target, LocalDate targetDate, LocalDate today) {
        BigDecimal missing = target.subtract(current);
        if (targetDate == null || missing.signum() <= 0) {
            return null;
        }
        long months = Math.max(1, ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(targetDate)));
        return missing.divide(BigDecimal.valueOf(months), 2, RoundingMode.UP);
    }

    public static BigDecimal spentOn(Map<UUID, BigDecimal> totals, UUID categoryId) {
        return totals.getOrDefault(categoryId, BigDecimal.ZERO).max(BigDecimal.ZERO);
    }

    /**
     * Gasto do mes por categoria; o de subcategoria soma tambem na categoria pai.
     * Fora do cartao vale a data do pagamento; no cartao, a parcela k cai no mes da compra + k - 1.
     */
    public static Map<UUID, BigDecimal> spentByCategory(YearMonth month, List<Entry> paid, List<Installment> installments) {
        Map<UUID, BigDecimal> totals = new HashMap<>();
        for (Entry entry : paid) {
            if (entry.type() == TransactionType.DESPESA && month.equals(monthOf(entry.date()))) {
                add(totals, entry.categoryId(), entry.parentId(), entry.amount());
            }
        }
        Map<UUID, List<Installment>> purchases = installments.stream()
                .filter(item -> !item.type().startsWith("INVOICE_"))
                .collect(Collectors.groupingBy(Installment::purchaseId));
        for (List<Installment> purchase : purchases.values()) {
            for (Installment item : purchase) {
                Installment source = item.amount().signum() < 0 ? creditedInstallment(item, purchase) : item;
                int number = source == null ? 1 : source.number();
                if (month.equals(monthOf(item.purchaseDate()).plusMonths(number - 1L))) {
                    add(totals, item.categoryId(), item.parentId(), item.amount());
                }
            }
        }
        return totals;
    }

    /**
     * Desconto de adiantamento aponta a parcela pela operacao. Estorno, pelo nome, que resiste ao
     * adiantamento; se a compra foi renomeada depois, vale a parcela da mesma fatura.
     */
    private static Installment creditedInstallment(Installment credit, List<Installment> purchase) {
        if (credit.advanceOperationId() != null) {
            return first(purchase, item -> credit.advanceOperationId().equals(item.advanceOperationId()));
        }
        String name = baseName(credit.name());
        Installment named = first(purchase, item -> baseName(item.name()).equals(name));
        return named != null ? named : first(purchase, item -> item.invoiceId().equals(credit.invoiceId()));
    }

    private static Installment first(List<Installment> purchase, Predicate<Installment> filter) {
        return purchase.stream()
                .filter(item -> item.amount().signum() > 0)
                .filter(filter)
                .min(Comparator.comparing(Installment::number))
                .orElse(null);
    }

    private static String baseName(String name) {
        return name.replace("Estorno: ", "").replace("Adiantamento de parcelas - ", "").trim();
    }

    private static YearMonth monthOf(long epoch) {
        return YearMonth.from(DateUtils.epochToLocalDate(epoch));
    }

    private static void add(Map<UUID, BigDecimal> totals, UUID categoryId, UUID parentId, BigDecimal amount) {
        totals.merge(categoryId, amount, BigDecimal::add);
        if (parentId != null) {
            totals.merge(parentId, amount, BigDecimal::add);
        }
    }
}
