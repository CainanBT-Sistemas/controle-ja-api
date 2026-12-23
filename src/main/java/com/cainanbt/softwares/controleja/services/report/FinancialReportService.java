package com.cainanbt.softwares.controleja.services.report;

import com.cainanbt.softwares.controleja.exceptions.models.ForbiddenException;
import com.cainanbt.softwares.controleja.services.EntitlementService;
import com.cainanbt.softwares.controleja.dtos.dashboard.ForecastDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.MonthlyOverviewDTO;
import com.cainanbt.softwares.controleja.dtos.dashboard.PurchaseSimulationDTO;
import com.cainanbt.softwares.controleja.entities.CreditCard;
import com.cainanbt.softwares.controleja.entities.Invoices;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.AccountsRepository;
import com.cainanbt.softwares.controleja.repositories.FinancialReportRepository;
import com.cainanbt.softwares.controleja.repositories.FinancialReportRepository.Entry;
import com.cainanbt.softwares.controleja.repositories.TransactionRepository;
import com.cainanbt.softwares.controleja.services.CreditCardService;
import com.cainanbt.softwares.controleja.services.invoices.InvoiceDateService;
import com.cainanbt.softwares.controleja.services.processors.TransactionHelper;
import com.cainanbt.softwares.controleja.services.report.FinancialReportCalculator.Event;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FinancialReportService {
    private static final int HISTORY_MONTHS = 6;
    private static final int ESTIMATE_DAYS = 90;
    private static final int MAX_INSTALLMENTS = 12;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

    private final FinancialReportCalculator calculator = new FinancialReportCalculator();

    private final FinancialReportRepository repository;
    private final TransactionRepository transactionRepository;
    private final AccountsRepository accountsRepository;
    private final CreditCardService creditCardService;
    private final InvoiceDateService invoiceDateService;
    private final TransactionHelper transactionHelper;
    private final EntitlementService entitlementService;

    private record CategoryKey(UUID id, String name, String color) {
    }

    private record MonthData(Map<CategoryKey, BigDecimal> incomeCategories, Map<CategoryKey, BigDecimal> expenseCategories) {
        BigDecimal income() {
            return total(incomeCategories);
        }

        BigDecimal expense() {
            return total(expenseCategories);
        }

        private static BigDecimal total(Map<CategoryKey, BigDecimal> categories) {
            return categories.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    public MonthlyOverviewDTO monthlyOverview(String month) {
        YearMonth selected = parseMonth(month);
        UUID userId = currentUserId();
        YearMonth first = selected.minusMonths(HISTORY_MONTHS - 1L);
        long start = startOf(first.atDay(1));
        long end = endOf(selected.atEndOfMonth());

        List<Entry> entries = new ArrayList<>(repository.findPaidEntries(userId, start, end));
        entries.addAll(repository.findInstallmentEntries(userId, start, end));
        Map<YearMonth, List<Entry>> byMonth = entries.stream()
                .filter(entry -> !isBalanceAdjustment(entry))
                .collect(Collectors.groupingBy(entry -> YearMonth.from(DateUtils.epochToLocalDate(entry.date()))));

        Map<YearMonth, MonthData> data = new LinkedHashMap<>();
        for (YearMonth current = first; !current.isAfter(selected); current = current.plusMonths(1)) {
            data.put(current, monthData(userId, current, byMonth.getOrDefault(current, List.of())));
        }

        MonthData report = data.get(selected);
        MonthData previous = data.get(selected.minusMonths(1));
        List<MonthlyOverviewDTO.MonthTotal> history = data.entrySet().stream()
                .map(item -> new MonthlyOverviewDTO.MonthTotal(item.getKey().toString(),
                        item.getValue().income(), item.getValue().expense()))
                .toList();
        BigDecimal income = report.income();
        BigDecimal expense = report.expense();
        return new MonthlyOverviewDTO(selected.toString(), income, expense, income.subtract(expense),
                calculator.health(income, expense),
                categoryAmounts(report.expenseCategories(), previous.expenseCategories()),
                categoryAmounts(report.incomeCategories(), previous.incomeCategories()), history);
    }

    private static List<MonthlyOverviewDTO.CategoryAmount> categoryAmounts(Map<CategoryKey, BigDecimal> current,
                                                                         Map<CategoryKey, BigDecimal> previous) {
        return current.entrySet().stream()
                .filter(item -> item.getValue().signum() != 0)
                .map(item -> new MonthlyOverviewDTO.CategoryAmount(item.getKey().id(), item.getKey().name(),
                        item.getKey().color(), item.getValue(), previous.getOrDefault(item.getKey(), BigDecimal.ZERO)))
                .sorted(Comparator.comparing(MonthlyOverviewDTO.CategoryAmount::amount).reversed())
                .toList();
    }

    private MonthData monthData(UUID userId, YearMonth month, List<Entry> entries) {
        Map<CategoryKey, BigDecimal> incomes = new LinkedHashMap<>();
        Map<CategoryKey, BigDecimal> expenses = new LinkedHashMap<>();
        for (Entry entry : entries) {
            CategoryKey key = entry.parentId() != null
                    ? new CategoryKey(entry.parentId(), entry.parentName(), entry.parentColor())
                    : new CategoryKey(entry.categoryId(), entry.categoryName(), entry.categoryColor());
            (entry.type() == TransactionType.RECEITA ? incomes : expenses).merge(key, entry.amount(), BigDecimal::add);
        }
        BigDecimal adjustments = transactionRepository.sumInvoiceAdjustments(userId,
                startOf(month.atDay(1)), endOf(month.atEndOfMonth()));
        if (adjustments != null && adjustments.signum() != 0) {
            expenses.put(new CategoryKey(null, "Ajustes de fatura", "#B7384A"), adjustments);
        }
        return new MonthData(incomes, expenses);
    }

    public ForecastDTO forecast() {
        UUID userId = currentUserId();
        LocalDate today = today();
        LocalDate end = YearMonth.from(today).atEndOfMonth();
        Cashflow cashflow = cashflow(userId, today, end);
        return calculator.forecast(currentBalance(userId), today, cashflow.events(), dailyEstimate(userId, today),
                cashflow.overdueIncome());
    }

    public PurchaseSimulationDTO simulatePurchase(BigDecimal amount, int installments, UUID creditCardId) {
        requirePlus();
        validatePurchase(amount, installments);
        UUID userId = currentUserId();
        LocalDate today = today();
        CreditCard card = creditCardId == null ? null : creditCardService.findMyCardById(creditCardId);
        List<LocalDate> dates = calculator.installmentDates(today, installments,
                card == null ? null : card.getCloseDay(), card == null ? null : card.getBestDay(), transactionHelper);
        LocalDate end = YearMonth.from(dates.get(dates.size() - 1)).atEndOfMonth();

        Set<YearMonth> incomeMonths = repository.findIncomeDates(userId, startOf(today), endOf(end)).stream()
                .map(date -> YearMonth.from(DateUtils.epochToLocalDate(date)))
                .collect(Collectors.toSet());
        boolean overLimit = card != null && amount.compareTo(card.getCurrentLimit()) > 0;
        return calculator.simulate(currentBalance(userId), today, cashflow(userId, today, end).events(),
                dailyEstimate(userId, today), amount, dates, incomeMonths, overLimit);
    }

    private record Cashflow(List<Event> events, BigDecimal overdueIncome) {
    }

    /** O que ainda vai entrar e sair das contas do saldo ate a data final; atrasados saem hoje. */
    private Cashflow cashflow(UUID userId, LocalDate today, LocalDate end) {
        List<Event> events = new ArrayList<>();
        BigDecimal overdueIncome = BigDecimal.ZERO;
        long endEpoch = endOf(end);

        for (var pending : repository.findPending(userId, endEpoch)) {
            LocalDate date = DateUtils.epochToLocalDate(pending.date());
            if (pending.type() == TransactionType.DESPESA) {
                events.add(new Event(latest(date, today), pending.name(), pending.amount().negate(), ForecastDTO.Kind.EXPENSE));
                continue;
            }
            BigDecimal remaining = Boolean.TRUE.equals(pending.trackItemReceipts())
                    ? pending.amount().subtract(pending.appliedAmount()) : pending.amount();
            if (remaining.signum() <= 0) continue;
            if (date.isBefore(today)) {
                overdueIncome = overdueIncome.add(remaining);
            } else {
                events.add(new Event(date, pending.name(), remaining, ForecastDTO.Kind.INCOME));
            }
        }

        for (var transfer : repository.findPendingTransfers(userId, endEpoch)) {
            if (transfer.originInBalance().equals(transfer.targetInBalance())) continue;
            LocalDate date = DateUtils.epochToLocalDate(transfer.date());
            boolean outflow = transfer.originInBalance();
            // entrada atrasada, como receita atrasada, nao e contada
            if (!outflow && date.isBefore(today)) continue;
            events.add(new Event(latest(date, today), transfer.name(),
                    outflow ? transfer.amount().negate() : transfer.amount(), ForecastDTO.Kind.TRANSFER));
        }

        for (Invoices invoice : repository.findOpenInvoices(userId)) {
            LocalDate due = invoiceDateService.calculateExpirationDate(invoice.getCreditCard(), invoice.getMonth(), invoice.getYear());
            if (due.isAfter(end)) continue;
            events.add(new Event(latest(due, today), "Fatura " + invoice.getCreditCard().getName(),
                    invoice.getAmount().negate(), ForecastDTO.Kind.INVOICE));
        }
        return new Cashflow(events, overdueIncome);
    }

    private BigDecimal currentBalance(UUID userId) {
        return accountsRepository.getAvailableBalanceByUserId(userId);
    }

    private BigDecimal dailyEstimate(UUID userId, LocalDate today) {
        BigDecimal total = repository.sumVariableExpenses(userId,
                startOf(today.minusDays(ESTIMATE_DAYS - 1L)), endOf(today));
        return total.divide(BigDecimal.valueOf(ESTIMATE_DAYS), 2, RoundingMode.HALF_UP);
    }

    private static boolean isBalanceAdjustment(Entry entry) {
        return "REAJUSTE_SALDO".equals(entry.categoryType()) || "Reajuste de Saldo".equals(entry.categoryName());
    }

    private static YearMonth parseMonth(String month) {
        try {
            YearMonth parsed = YearMonth.parse(month);
            if (parsed.getYear() >= 2000 && parsed.getYear() <= 2100) return parsed;
        } catch (DateTimeParseException ignored) {
            // cai no erro padrao abaixo
        }
        throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Informe o mês no formato AAAA-MM.");
    }

    private static void validatePurchase(BigDecimal amount, int installments) {
        if (amount.signum() <= 0 || amount.compareTo(MAX_AMOUNT) > 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "Informe um valor maior que zero, com até duas casas decimais.");
        }
        if (installments < 1 || installments > MAX_INSTALLMENTS) {
            throw new BadRequestException(ConstsMessages.ERROR_TITLE, "A compra pode ter de 1 a 12 parcelas.");
        }
    }

    private static LocalDate latest(LocalDate date, LocalDate today) {
        return date.isBefore(today) ? today : date;
    }

    private static LocalDate today() {
        return LocalDate.now(DateUtils.zoneId);
    }

    private static long startOf(LocalDate date) {
        return DateUtils.localDateToEpoch(date);
    }

    private static long endOf(LocalDate date) {
        return DateUtils.localDateToEpoch(date.plusDays(1)) - 1;
    }

    private void requirePlus() {
        if (!entitlementService.resolvePlan(SecurityContextUtils.getCurrentUser()).isPlusEquivalent()) {
            throw new ForbiddenException("Recurso do Plus", "O \"Posso comprar?\" faz parte do plano Plus.");
        }
    }

    private static UUID currentUserId() {
        return SecurityContextUtils.getCurrentUser().getId();
    }
}
