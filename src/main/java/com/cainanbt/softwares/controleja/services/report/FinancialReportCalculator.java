package com.cainanbt.softwares.controleja.services.report;

import com.cainanbt.softwares.controleja.dtos.dashboard.ForecastDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.MonthlyOverviewDTO.Health;
import com.cainanbt.softwares.controleja.dtos.dashboard.MonthlyOverviewDTO.HealthStatus;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO.MonthStatus;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO.Reason;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO.Result;
import com.cainanbt.softwares.controleja.services.processors.CreditCardExpenseProcessor;
import com.cainanbt.softwares.controleja.services.processors.TransactionHelper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Regras puras dos relatorios: saude do mes, previsao de caixa e simulacao de compra.
 */
public class FinancialReportCalculator {
    private static final BigDecimal HEALTHY_LIMIT = new BigDecimal("0.80");

    /** Valor negativo representa saida. */
    public record Event(LocalDate date, String description, BigDecimal amount, ForecastDTO.Kind kind) {
    }

    private record MonthBalance(YearMonth month, BigDecimal end, BigDecimal lowest, LocalDate lowestDate,
                                ForecastDTO.Status status) {
    }

    public Health health(BigDecimal income, BigDecimal expense) {
        if (income.signum() <= 0) return new Health(HealthStatus.NO_DATA, null);
        HealthStatus status = expense.compareTo(income.multiply(HEALTHY_LIMIT)) <= 0 ? HealthStatus.HEALTHY
                : expense.compareTo(income) <= 0 ? HealthStatus.ATTENTION : HealthStatus.NEGATIVE;
        return new Health(status, expense.divide(income, 4, RoundingMode.HALF_UP));
    }

    public ForecastDTO forecast(BigDecimal balance, LocalDate today, List<Event> events, BigDecimal dailyEstimate,
                                BigDecimal overdueIncome) {
        List<Event> sorted = sort(events);
        MonthBalance month = project(balance, today, YearMonth.from(today), sorted, dailyEstimate).get(0);
        List<ForecastDTO.Item> items = sorted.stream()
                .map(e -> new ForecastDTO.Item(e.date(), e.description(), e.amount(), e.kind()))
                .toList();
        return new ForecastDTO(balance, month.end(), month.lowest(), month.lowestDate(), dailyEstimate,
                overdueIncome, month.status(), items);
    }

    /** Sem cartao (closeDay nulo) a primeira parcela sai hoje; com cartao, segue o vencimento da fatura. */
    public List<LocalDate> installmentDates(LocalDate today, int installments, Integer closeDay, Integer bestDay,
                                            TransactionHelper helper) {
        List<LocalDate> dates = new ArrayList<>(installments);
        for (int index = 0; index < installments; index++) {
            LocalDate date = today.plusMonths(index);
            if (closeDay != null) {
                date = helper.calculateInvoiceDate(today.atStartOfDay().plusMonths(index), closeDay, bestDay).toLocalDate();
            }
            dates.add(date.isBefore(today) ? today : date);
        }
        return dates;
    }

    public PurchaseSimulationDTO simulate(BigDecimal balance, LocalDate today, List<Event> events,
                                          BigDecimal dailyEstimate, BigDecimal amount, List<LocalDate> dates,
                                          Set<YearMonth> incomeMonths, boolean overCardLimit) {
        List<BigDecimal> parts = CreditCardExpenseProcessor.splitAmount(amount, dates.size());
        List<Event> all = new ArrayList<>(events);
        for (int index = 0; index < dates.size(); index++) {
            all.add(new Event(dates.get(index), "Compra simulada", parts.get(index).negate(), ForecastDTO.Kind.EXPENSE));
        }
        YearMonth current = YearMonth.from(today);
        YearMonth last = YearMonth.from(dates.get(dates.size() - 1));

        List<PurchaseSimulationDTO.Month> months = new ArrayList<>();
        for (MonthBalance month : project(balance, today, last, sort(all), dailyEstimate)) {
            BigDecimal installment = BigDecimal.ZERO;
            for (int index = 0; index < dates.size(); index++) {
                if (YearMonth.from(dates.get(index)).equals(month.month())) installment = installment.add(parts.get(index));
            }
            boolean noData = month.month().isAfter(current) && !incomeMonths.contains(month.month());
            months.add(new PurchaseSimulationDTO.Month(month.month().toString(), installment,
                    noData ? null : month.end(), noData ? null : month.lowest(),
                    noData ? MonthStatus.NO_DATA : MonthStatus.valueOf(month.status().name())));
        }
        return verdict(months, overCardLimit);
    }

    private PurchaseSimulationDTO verdict(List<PurchaseSimulationDTO.Month> months, boolean overCardLimit) {
        int comfortable = count(months, MonthStatus.OK);
        int tight = count(months, MonthStatus.TIGHT);
        int shortage = count(months, MonthStatus.SHORT);
        if (overCardLimit) {
            return new PurchaseSimulationDTO(Result.NOT_FITS, null, null, null, Reason.CARD_LIMIT,
                    "O valor passa do limite disponível no cartão.", months, comfortable, tight, shortage);
        }
        if (count(months, MonthStatus.NO_DATA) > 0) {
            return new PurchaseSimulationDTO(Result.NO_DATA, null, null, null, Reason.NO_INCOME,
                    "Lance as receitas dos próximos meses para simular.", months, comfortable, tight, shortage);
        }
        MonthStatus severity = shortage > 0 ? MonthStatus.SHORT : tight > 0 ? MonthStatus.TIGHT : MonthStatus.OK;
        PurchaseSimulationDTO.Month worst = months.stream().filter(m -> m.status() == severity)
                .min(Comparator.comparing(PurchaseSimulationDTO.Month::lowestBalance))
                .orElseThrow();
        Result result = switch (severity) {
            case SHORT -> Result.NOT_FITS;
            case TIGHT -> Result.TIGHT;
            default -> Result.FITS;
        };
        String message = switch (result) {
            case NOT_FITS -> "Não cabe: o saldo ficaria negativo.";
            case TIGHT -> "Cabe, mas o dinheiro fica apertado.";
            default -> "Cabe no seu orçamento.";
        };
        return new PurchaseSimulationDTO(result, worst.month(), worst.lowestBalance(), worst.endBalance(),
                result == Result.FITS ? null : Reason.BALANCE, message, months, comfortable, tight, shortage);
    }

    private static int count(List<PurchaseSimulationDTO.Month> months, MonthStatus status) {
        return (int) months.stream().filter(m -> m.status() == status).count();
    }

    /** No mesmo dia, saidas antes das entradas. */
    private static List<Event> sort(List<Event> events) {
        return events.stream().sorted(Comparator.comparing(Event::date).thenComparing(Event::amount)).toList();
    }

    /**
     * Encadeia o saldo mes a mes. Apertado: sobra menor que o gasto diario estimado ate o fim daquele mes.
     */
    private List<MonthBalance> project(BigDecimal balance, LocalDate today, YearMonth last, List<Event> sorted,
                                       BigDecimal dailyEstimate) {
        List<MonthBalance> result = new ArrayList<>();
        BigDecimal running = balance;
        for (YearMonth month = YearMonth.from(today); !month.isAfter(last); month = month.plusMonths(1)) {
            BigDecimal lowest = running;
            LocalDate lowestDate = month.equals(YearMonth.from(today)) ? today : month.atDay(1);
            for (Event event : sorted) {
                if (!YearMonth.from(event.date()).equals(month)) continue;
                running = running.add(event.amount());
                if (running.compareTo(lowest) < 0) {
                    lowest = running;
                    lowestDate = event.date();
                }
            }
            long days = ChronoUnit.DAYS.between(today, month.atEndOfMonth()) + 1;
            ForecastDTO.Status status = lowest.signum() < 0 ? ForecastDTO.Status.SHORT
                    : running.compareTo(dailyEstimate.multiply(BigDecimal.valueOf(days))) < 0
                    ? ForecastDTO.Status.TIGHT : ForecastDTO.Status.OK;
            result.add(new MonthBalance(month, running, lowest, lowestDate, status));
        }
        return result;
    }
}
