package com.cainanbt.softwares.controleja.services.report;

import com.cainanbt.softwares.controleja.dtos.dashboard.ForecastDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.MonthlyOverviewDTO.HealthStatus;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO.Reason;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO.Result;
import com.cainanbt.softwares.controleja.services.processors.TransactionHelper;
import com.cainanbt.softwares.controleja.services.report.FinancialReportCalculator.Event;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class FinancialReportCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 10);
    private final FinancialReportCalculator calculator = new FinancialReportCalculator();
    private final TransactionHelper helper = new TransactionHelper(null, null, null);

    private static BigDecimal money(String value) {
        return new BigDecimal(value);
    }

    private static Event event(String date, String amount) {
        return new Event(LocalDate.parse(date), "item", money(amount),
                amount.startsWith("-") ? ForecastDTO.Kind.EXPENSE : ForecastDTO.Kind.INCOME);
    }

    @ParameterizedTest
    @CsvSource({"100, 80, HEALTHY", "100, 80.01, ATTENTION", "100, 100, ATTENTION", "100, 100.01, NEGATIVE",
            "0, 10, NO_DATA", "1000000, 800000.01, ATTENTION"})
    void healthLimits(String income, String expense, HealthStatus status) {
        assertEquals(status, calculator.health(money(income), money(expense)).status());
    }

    @Test
    void rentBeforeSalaryIsShortEvenWithPositiveEnd() {
        ForecastDTO forecast = calculator.forecast(money("500"), TODAY,
                List.of(event("2026-03-20", "3000"), event("2026-03-15", "-1200")), BigDecimal.ZERO, BigDecimal.ZERO);

        assertEquals(money("-700"), forecast.lowestBalance());
        assertEquals(LocalDate.of(2026, 3, 15), forecast.lowestDate());
        assertEquals(money("2300"), forecast.endBalance());
        assertEquals(ForecastDTO.Status.SHORT, forecast.status());
    }

    @Test
    void outflowsComeFirstOnTheSameDayAndTightUsesRemainingDays() {
        ForecastDTO forecast = calculator.forecast(money("100"), TODAY,
                List.of(event("2026-03-15", "200"), event("2026-03-15", "-90")), money("10"), BigDecimal.ZERO);

        assertEquals(money("-90"), forecast.items().get(0).amount());
        assertEquals(money("10"), forecast.lowestBalance());
        // 22 dias restantes (10 a 31) x 10 = 220 > 210
        assertEquals(ForecastDTO.Status.TIGHT, forecast.status());
    }

    private PurchaseSimulationDTO simulate(String balance, String amount, int installments, Integer closeDay,
                                           List<Event> events, Set<YearMonth> incomeMonths, boolean overLimit) {
        List<LocalDate> dates = calculator.installmentDates(TODAY, installments, closeDay, closeDay == null ? null : 20, helper);
        return calculator.simulate(money(balance), TODAY, events, BigDecimal.ZERO, money(amount), dates, incomeMonths, overLimit);
    }

    private static final Set<YearMonth> ALL_MONTHS = Set.of(YearMonth.of(2026, 3), YearMonth.of(2026, 4),
            YearMonth.of(2026, 5), YearMonth.of(2026, 6));

    @Test
    void splitsCentsOnTheFirstInstallmentAndCountsMonths() {
        PurchaseSimulationDTO result = simulate("80", "100.00", 3, null, List.of(), ALL_MONTHS, false);

        assertEquals(List.of(money("33.34"), money("33.33"), money("33.33")),
                result.months().stream().map(PurchaseSimulationDTO.Month::installment).toList());
        assertEquals(List.of("2026-03", "2026-04", "2026-05"),
                result.months().stream().map(PurchaseSimulationDTO.Month::month).toList());
        assertEquals(2, result.comfortableMonths());
        assertEquals(1, result.shortMonths());
        assertEquals(0, result.tightMonths());
        assertEquals(Result.NOT_FITS, result.result());
        assertEquals(Reason.BALANCE, result.reason());
        assertEquals("2026-05", result.worstMonth());
        assertEquals(money("-20.00"), result.lowestBalance());
    }

    @Test
    void cardPurchaseFollowsTheClosingDay() {
        // hoje 10: antes do fechamento (15) vence em março; depois do fechamento (5) vence em abril
        assertEquals(YearMonth.of(2026, 3), YearMonth.from(calculator.installmentDates(TODAY, 1, 15, 20, helper).get(0)));
        assertEquals(YearMonth.of(2026, 4), YearMonth.from(calculator.installmentDates(TODAY, 1, 5, 20, helper).get(0)));

        PurchaseSimulationDTO result = simulate("1000", "100", 1, 5, List.of(), ALL_MONTHS, false);
        assertEquals(List.of("2026-03", "2026-04"), result.months().stream().map(PurchaseSimulationDTO.Month::month).toList());
        assertEquals(money("0"), result.months().get(0).installment());
        assertEquals(Result.FITS, result.result());
        assertNull(result.reason());
    }

    @Test
    void overCardLimitDoesNotFit() {
        PurchaseSimulationDTO result = simulate("1000", "100", 1, 15, List.of(), ALL_MONTHS, true);

        assertEquals(Result.NOT_FITS, result.result());
        assertEquals(Reason.CARD_LIMIT, result.reason());
    }

    @Test
    void futureMonthWithoutLaunchedIncomeHasNoData() {
        PurchaseSimulationDTO result = simulate("1000", "200", 2, null, List.of(), Set.of(YearMonth.of(2026, 3)), false);

        assertEquals(Result.NO_DATA, result.result());
        assertEquals(Reason.NO_INCOME, result.reason());
        assertEquals(PurchaseSimulationDTO.MonthStatus.NO_DATA, result.months().get(1).status());
        assertEquals(1, result.comfortableMonths());
    }
}
