package com.cainanbt.softwares.controleja.services.goals;

import com.cainanbt.softwares.controleja.enums.GoalStatus;
import com.cainanbt.softwares.controleja.enums.GoalType;
import com.cainanbt.softwares.controleja.repositories.GoalSpendingRepository.Installment;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class GoalCalculatorTest {
    private final UUID category = UUID.randomUUID();
    private final UUID parent = UUID.randomUUID();
    private final UUID purchase = UUID.randomUUID();

    @ParameterizedTest
    @CsvSource({"79.99,100,OK", "80,100,NEAR", "100,100,NEAR", "100.01,100,EXCEEDED",
            "799999.99,1000000,OK", "1000000.01,1000000,EXCEEDED"})
    void limitStatusUsesUnroundedValues(BigDecimal current, BigDecimal target, GoalStatus expected) {
        assertEquals(expected, GoalCalculator.status(GoalType.SPENDING_LIMIT, current, target));
    }

    @Test
    void savingsIsAchievedFromOneHundredPercent() {
        assertEquals(GoalStatus.OK, status("99.99"));
        assertEquals(GoalStatus.ACHIEVED, status("100"));
        assertEquals(new BigDecimal("99.99"), GoalCalculator.percent(new BigDecimal("99.999"), new BigDecimal("100")));
    }

    @Test
    void monthlyNeededDividesTheGapByAtLeastOneMonth() {
        LocalDate today = LocalDate.of(2026, 12, 23);
        assertEquals(new BigDecimal("33.34"), needed("0", LocalDate.of(2027, 3, 1), today));
        assertEquals(new BigDecimal("100.00"), needed("0", LocalDate.of(2026, 12, 31), today));
        assertEquals(new BigDecimal("100.00"), needed("0", LocalDate.of(2026, 1, 1), today));
        assertNull(needed("0", null, today));
        assertNull(needed("100", LocalDate.of(2027, 3, 1), today));
    }

    @Test
    void installmentKCountsInPurchaseMonthPlusKMinusOneAcrossYears() {
        var items = List.of(part(1, "40", "Compra (1/3)"), part(2, "30", "Compra (2/3)"), part(3, "30", "Compra (3/3)"));
        assertEquals(new BigDecimal("40"), spent("2026-12", items));
        assertEquals(new BigDecimal("30"), spent("2027-01", items));
        assertEquals(new BigDecimal("30"), spent("2027-02", items));
        assertNull(spent("2027-03", items));
    }

    @Test
    void refundAbatesTheMonthOfTheRefundedInstallmentEvenAfterAdvance() {
        var items = List.of(part(1, "40", "Compra (1/3)"),
                part(2, "30", "Adiantamento de parcelas - Compra (2/3)"), part(3, "30", "Compra (3/3)"),
                new Installment(purchase, UUID.randomUUID(), date(), 1, new BigDecimal("-10"),
                        "Estorno: Compra (2/3)", "RECEITA", null, category, parent));
        assertEquals(new BigDecimal("40"), spent("2026-12", items));
        assertEquals(new BigDecimal("20"), spent("2027-01", items));
    }

    @Test
    void refundOfARenamedPurchaseFallsBackToTheSameInvoice() {
        UUID invoice = UUID.randomUUID();
        var items = List.of(part(1, "40", "Novo nome (1/2)"),
                new Installment(purchase, invoice, date(), 2, new BigDecimal("30"), "Novo nome (2/2)",
                        "DESPESA", null, category, parent),
                new Installment(purchase, invoice, date(), 1, new BigDecimal("-10"), "Estorno: Compra (2/2)",
                        "RECEITA", null, category, parent));
        assertEquals(new BigDecimal("40"), spent("2026-12", items));
        assertEquals(new BigDecimal("20"), spent("2027-01", items));
    }

    @Test
    void advanceDiscountAbatesTheAdvancedInstallmentAndChargesAreIgnored() {
        UUID operation = UUID.randomUUID();
        UUID invoice = UUID.randomUUID();
        var items = List.of(part(1, "40", "Compra (1/2)"),
                new Installment(purchase, invoice, date(), 2, new BigDecimal("30"), "Compra (2/2)",
                        "DESPESA", operation, category, parent),
                new Installment(purchase, invoice, date(), 1, new BigDecimal("-5"), "Desconto Adiantamento",
                        "RECEITA", operation, category, parent),
                new Installment(purchase, invoice, date(), 1, new BigDecimal("7"), "Juros",
                        "INVOICE_INTEREST", null, category, parent));
        assertEquals(new BigDecimal("40"), spent("2026-12", items));
        assertEquals(new BigDecimal("25"), spent("2027-01", items));
    }

    @Test
    void subcategorySpendingAlsoCountsForTheParentAndCreditsNeverGoBelowZero() {
        var items = List.of(part(1, "40", "Compra"));
        var totals = GoalCalculator.spentByCategory(YearMonth.of(2026, 12), List.of(), items);
        assertEquals(new BigDecimal("40"), totals.get(category));
        assertEquals(new BigDecimal("40"), totals.get(parent));
        assertEquals(BigDecimal.ZERO, GoalCalculator.spentOn(Map.of(category, new BigDecimal("-3")), category));
    }

    private Installment part(int number, String amount, String name) {
        return new Installment(purchase, UUID.randomUUID(), date(), number, new BigDecimal(amount), name,
                "DESPESA", null, category, parent);
    }

    private static long date() {
        return DateUtils.localDateToEpoch(LocalDate.of(2026, 12, 31));
    }

    private BigDecimal spent(String month, List<Installment> items) {
        return GoalCalculator.spentByCategory(YearMonth.parse(month), List.of(), items).get(category);
    }

    private static GoalStatus status(String current) {
        return GoalCalculator.status(GoalType.SAVINGS, new BigDecimal(current), new BigDecimal("100"));
    }

    private static BigDecimal needed(String current, LocalDate target, LocalDate today) {
        return GoalCalculator.monthlyNeeded(new BigDecimal(current), new BigDecimal("100"), target, today);
    }
}
