package com.cainanbt.softwares.controleja.services.salary;

import com.cainanbt.softwares.controleja.dtos.salary.SalaryDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryDeductionDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryPayDayDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryPaymentDTO;
import com.cainanbt.softwares.controleja.enums.PayDayType;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryResponseDTO;
import com.cainanbt.softwares.controleja.entities.GoalSettings;
import com.cainanbt.softwares.controleja.entities.SalaryDeduction;
import com.cainanbt.softwares.controleja.entities.SalaryProfile;
import com.cainanbt.softwares.controleja.entities.SalaryReceipt;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.GoalSettingsRepository;
import com.cainanbt.softwares.controleja.repositories.SalaryProfileRepository;
import com.cainanbt.softwares.controleja.repositories.SalaryReceiptRepository;
import com.cainanbt.softwares.controleja.services.EntitlementService;
import com.cainanbt.softwares.controleja.services.InvoicesService;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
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
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Cadastro do salario, calculo do liquido, conferencia e historico sao gratis; so o aviso de
 * Imposto de Renda e do Plus.
 */
@Service
@RequiredArgsConstructor
@Transactional
public class SalaryService {

    private final SalaryProfileRepository profiles;
    private final SalaryReceiptRepository receipts;
    private final GoalSettingsRepository goalSettings;
    private final EntitlementService entitlements;
    private final TaxTables tables;
    private final SalaryLauncher launcher;
    private final InvoicesService invoicesService;

    @Transactional(readOnly = true)
    public SalaryResponseDTO get() {
        return response(currentUser(), profiles.findById(currentUser().getId()).orElse(null));
    }

    /** Calculo sem gravar, para o resumo antes de concluir. */
    @Transactional(readOnly = true)
    public SalaryResponseDTO.Preview preview(SalaryDTO dto) {
        SalaryProfile profile = new SalaryProfile();
        fill(profile, dto);
        if (!profile.isFixedSalary()) {
            throw new BadRequestException("Erro", "Informe o salário para calcular.");
        }
        SalaryResponseDTO.Breakdown breakdown = breakdown(profile);
        return new SalaryResponseDTO.Preview(breakdown, parts(profile, breakdown, today()));
    }

    public SalaryResponseDTO save(SalaryDTO dto) {
        Users user = currentUser();
        SalaryProfile profile = profiles.findById(user.getId()).orElseGet(SalaryProfile::new);
        profile.setUserId(user.getId());
        fill(profile, dto);
        profile.setUpdatedAt(DateUtils.getEpochNow());
        BigDecimal net = null;
        if (profile.isFixedSalary()) {
            SalaryResponseDTO.Breakdown breakdown = breakdown(profile);
            net = breakdown.net();
            parts(profile, breakdown, today());
        }
        profiles.save(profile);
        sync(user, profile, true);
        // As sugestoes de metas usam o liquido.
        GoalSettings settings = goalSettings.findById(user.getId()).orElseGet(GoalSettings::new);
        settings.setUserId(user.getId());
        settings.setNetSalary(net);
        goalSettings.save(settings);
        return response(user, profile);
    }

    /** Lanca o que falta do mes atual e do seguinte; o app chama ao abrir. */
    public SalaryResponseDTO sync() {
        Users user = currentUser();
        SalaryProfile profile = profiles.findById(user.getId()).orElse(null);
        if (profile != null) {
            sync(user, profile, false);
        }
        return response(user, profile);
    }

    private void sync(Users user, SalaryProfile profile, boolean update) {
        List<SalaryLauncher.Payment> payments = new ArrayList<>();
        if (profile.isFixedSalary() && profile.getLaunchAccountId() != null) {
            SalaryResponseDTO.Breakdown breakdown = breakdown(profile);
            List<BigDecimal> amounts = amounts(profile, breakdown);
            for (YearMonth month : currentAndNext()) {
                for (int part = 1; part <= amounts.size(); part++) {
                    LocalDate date = date(profile, month, part);
                    if (date != null) {
                        payments.add(new SalaryLauncher.Payment(month.toString(), part, date,
                                amounts.get(part - 1), label(profile, part)));
                    }
                }
            }
        }
        launcher.sync(user, profile.getLaunchAccountId(), payments, update);
    }

    /** Apaga tudo o que foi informado sobre o salario. */
    public void delete() {
        UUID userId = currentUser().getId();
        launcher.sync(currentUser(), null, List.of(), true);
        receipts.deleteByUserId(userId);
        profiles.findById(userId).ifPresent(profiles::delete);
        goalSettings.findById(userId).ifPresent(settings -> settings.setNetSalary(null));
    }

    public SalaryResponseDTO confirm(String month, int part, BigDecimal received) {
        Users user = currentUser();
        SalaryProfile profile = profiles.findById(user.getId())
                .filter(SalaryProfile::isFixedSalary)
                .orElseThrow(() -> new BadRequestException("Erro", "Cadastre o salário antes."));
        List<BigDecimal> amounts = amounts(profile, breakdown(profile));
        if (part < 1 || part > amounts.size()) {
            throw new BadRequestException("Erro", "Pagamento inválido.");
        }
        String reference = confirmableMonth(month);
        // Mexe no saldo: mesma trava dos demais lancamentos.
        invoicesService.lockPaymentsForUser(user.getId());
        SalaryReceipt receipt = receipts.findByUserIdAndMonthAndPart(user.getId(), reference, part).orElseGet(() -> {
            SalaryReceipt created = new SalaryReceipt();
            created.setId(ID.generate());
            created.setUserId(user.getId());
            created.setMonth(reference);
            created.setPart(part);
            created.setExpected(amounts.get(part - 1));
            return created;
        });
        receipt.setReceived(received);
        receipts.save(receipt);
        launcher.confirm(user, reference, part, received);
        return response(user, profile);
    }

    private static void fill(SalaryProfile profile, SalaryDTO dto) {
        profile.setFixedSalary(dto.fixedSalary());
        profile.getDeductions().clear();
        if (!dto.fixedSalary()) {
            profile.setGrossSalary(null);
            profile.setDependents(0);
            payment(profile, null);
            profile.setLaunchAccountId(null);
            return;
        }
        if (dto.grossSalary() == null) {
            throw new BadRequestException("Erro", "Informe o salário sem os descontos.");
        }
        profile.setGrossSalary(dto.grossSalary());
        profile.setDependents(dto.dependents() == null ? 0 : dto.dependents());
        payment(profile, dto.payment());
        profile.setLaunchAccountId(dto.launchAccountId());
        if (dto.launchAccountId() != null && (profile.getFirstDay() == null
                || profile.getPayCount() == 2 && profile.getSecondDay() == null)) {
            throw new BadRequestException("Erro", "Para lançar nas transações, informe o dia de cada pagamento.");
        }
        if (dto.deductions() != null) {
            dto.deductions().forEach(item -> profile.getDeductions()
                    .add(new SalaryDeduction(item.name().trim(), item.amount())));
        }
    }

    private static void payment(SalaryProfile profile, SalaryPaymentDTO payment) {
        int count = payment == null ? 1 : payment.count();
        SalaryPayDayDTO first = payment == null ? null : payment.first();
        SalaryPayDayDTO second = count == 2 ? payment.second() : null;
        boolean amounts = count == 2 && payment.firstAmount() != null && payment.secondAmount() != null;
        if (count == 2 && !amounts && payment.advancePercent() == null) {
            throw new BadRequestException("Erro", "Informe a divisão do pagamento.");
        }
        checkDay(first);
        checkDay(second);
        profile.setPayCount(count);
        profile.setFirstDayType(first == null ? null : first.type());
        profile.setFirstDay(first == null ? null : first.day());
        profile.setSecondDayType(second == null ? null : second.type());
        profile.setSecondDay(second == null ? null : second.day());
        profile.setAdvancePercent(count == 2 && !amounts ? payment.advancePercent() : null);
        profile.setFirstAmount(amounts ? payment.firstAmount() : null);
        profile.setSecondAmount(amounts ? payment.secondAmount() : null);
    }

    private static void checkDay(SalaryPayDayDTO day) {
        if (day != null && day.type() == PayDayType.BUSINESS && day.day() > 23) {
            throw new BadRequestException("Erro", "Informe um dia útil de 1 a 23.");
        }
    }

    /** Uma parte e o liquido; em duas, o adiantamento sai do bruto e o restante fecha o liquido. */
    private static List<BigDecimal> amounts(SalaryProfile profile, SalaryResponseDTO.Breakdown breakdown) {
        if (profile.getPayCount() != 2) {
            return List.of(breakdown.net());
        }
        if (profile.getFirstAmount() != null) {
            return List.of(profile.getFirstAmount(), profile.getSecondAmount());
        }
        BigDecimal advance = breakdown.gross().multiply(BigDecimal.valueOf(profile.getAdvancePercent()))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        BigDecimal rest = breakdown.net().subtract(advance);
        if (rest.signum() <= 0) {
            throw new BadRequestException("Erro", "O adiantamento é maior que o valor líquido.");
        }
        return List.of(advance, rest);
    }

    private static LocalDate date(SalaryProfile profile, YearMonth month, int part) {
        PayDayType type = part == 1 ? profile.getFirstDayType() : profile.getSecondDayType();
        Integer day = part == 1 ? profile.getFirstDay() : profile.getSecondDay();
        if (type == null || day == null) {
            return null;
        }
        return type == PayDayType.BUSINESS ? BusinessDays.nthBusinessDay(month, day)
                : BusinessDays.fixedDay(month, day);
    }

    private static String label(SalaryProfile profile, int part) {
        if (profile.getPayCount() != 2) {
            return "Salário";
        }
        return part == 1 ? "Salário (adiantamento)" : "Salário (restante)";
    }

    private static List<SalaryResponseDTO.Part> parts(SalaryProfile profile,
                                                      SalaryResponseDTO.Breakdown breakdown, LocalDate today) {
        List<BigDecimal> amounts = amounts(profile, breakdown);
        List<SalaryResponseDTO.Part> parts = new ArrayList<>();
        for (int part = 1; part <= amounts.size(); part++) {
            LocalDate next = date(profile, YearMonth.from(today), part);
            if (next != null && next.isBefore(today)) {
                next = date(profile, YearMonth.from(today).plusMonths(1), part);
            }
            parts.add(new SalaryResponseDTO.Part(part, amounts.get(part - 1), next));
        }
        return parts;
    }

    private List<SalaryResponseDTO.Occurrence> occurrences(Users user, SalaryProfile profile,
                                                           SalaryResponseDTO.Breakdown breakdown) {
        List<BigDecimal> amounts = amounts(profile, breakdown);
        List<SalaryResponseDTO.Occurrence> occurrences = new ArrayList<>();
        List<SalaryLauncher.Paid> paid = launcher.paid(user);
        for (YearMonth month : currentAndNext()) {
            for (int part = 1; part <= amounts.size(); part++) {
                LocalDate date = date(profile, month, part);
                if (date == null) {
                    continue;
                }
                int number = part;
                BigDecimal received = paid.stream()
                        .filter(item -> item.month().equals(month.toString()) && item.part() == number)
                        .map(SalaryLauncher.Paid::received)
                        .findFirst()
                        .orElseGet(() -> receipts
                                .findByUserIdAndMonthAndPart(user.getId(), month.toString(), number)
                                .map(SalaryReceipt::getReceived).orElse(null));
                occurrences.add(new SalaryResponseDTO.Occurrence(month.toString(), part, date,
                        amounts.get(part - 1), received, launcher.isPaid(user, month.toString(), part)));
            }
        }
        return occurrences;
    }

    private static List<YearMonth> currentAndNext() {
        YearMonth month = YearMonth.from(today());
        return List.of(month, month.plusMonths(1));
    }

    private static LocalDate today() {
        return LocalDate.now(DateUtils.zoneId);
    }

    private SalaryResponseDTO.Breakdown breakdown(SalaryProfile profile) {
        int year = LocalDate.now(DateUtils.zoneId).getYear();
        TaxTables.Table table = tables.forYear(year);
        BigDecimal gross = profile.getGrossSalary();
        BigDecimal inss = SalaryCalculator.inss(gross, table);
        BigDecimal irrf = SalaryCalculator.irrf(gross, profile.getDependents(), table);
        BigDecimal other = profile.getDeductions().stream().map(SalaryDeduction::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal net = gross.subtract(inss).subtract(irrf).subtract(other);
        if (net.signum() <= 0) {
            throw new BadRequestException("Erro", "Os descontos não podem ser maiores que o salário.");
        }
        return new SalaryResponseDTO.Breakdown(gross, inss, irrf, other, net, table.year(), table.year() < year);
    }

    private SalaryResponseDTO response(Users user, SalaryProfile profile) {
        boolean plus = isPlus(user);
        if (profile == null) {
            return new SalaryResponseDTO(false, null, null, 0, List.of(), null, null, null, List.of(), List.of(), plus,
                    null, List.of());
        }
        List<SalaryDeductionDTO> deductions = profile.getDeductions().stream()
                .map(item -> new SalaryDeductionDTO(item.getName(), item.getAmount())).toList();
        SalaryResponseDTO.Breakdown breakdown = profile.isFixedSalary() ? breakdown(profile) : null;
        SalaryResponseDTO.TaxNotice notice = null;
        List<SalaryResponseDTO.Receipt> history = List.of();
        if (profile.isFixedSalary()) {
            history = history(user);
        }
        if (plus && profile.isFixedSalary()) {
            TaxTables.Filing filing = tables.filing();
            BigDecimal annual = profile.getGrossSalary().multiply(BigDecimal.valueOf(12));
            notice = new SalaryResponseDTO.TaxNotice(annual.compareTo(filing.limit()) > 0, annual,
                    filing.limit(), filing.year());
        }
        List<SalaryResponseDTO.Part> parts = breakdown == null ? List.of() : parts(profile, breakdown, today());
        List<SalaryResponseDTO.Occurrence> occurrences = breakdown != null
                ? occurrences(user, profile, breakdown) : List.of();
        return new SalaryResponseDTO(true, profile.isFixedSalary(), profile.getGrossSalary(),
                profile.getDependents(), deductions, paymentDTO(profile), profile.getLaunchAccountId(), breakdown,
                parts, occurrences, plus, notice, history);
    }

    /** O valor da transacao paga vale mais que o conferido antes, para o historico nao ficar para tras. */
    private List<SalaryResponseDTO.Receipt> history(Users user) {
        Map<String, SalaryResponseDTO.Receipt> history = new TreeMap<>(Comparator.reverseOrder());
        receipts.findTop24ByUserIdOrderByMonthDescPartDesc(user.getId())
                .forEach(item -> history.put(item.getMonth() + "-" + item.getPart(), new SalaryResponseDTO.Receipt(
                        item.getMonth(), item.getPart(), item.getExpected(), item.getReceived())));
        launcher.paid(user).forEach(item -> {
            String key = item.month() + "-" + item.part();
            SalaryResponseDTO.Receipt saved = history.get(key);
            history.put(key, new SalaryResponseDTO.Receipt(item.month(), item.part(),
                    saved == null ? item.expected() : saved.expected(), item.received()));
        });
        return history.values().stream().limit(24).toList();
    }

    private static SalaryPaymentDTO paymentDTO(SalaryProfile profile) {
        if (!profile.isFixedSalary()) {
            return null;
        }
        return new SalaryPaymentDTO(profile.getPayCount(),
                profile.getFirstDay() == null ? null
                        : new SalaryPayDayDTO(profile.getFirstDayType(), profile.getFirstDay()),
                profile.getSecondDay() == null ? null
                        : new SalaryPayDayDTO(profile.getSecondDayType(), profile.getSecondDay()),
                profile.getAdvancePercent(), profile.getFirstAmount(), profile.getSecondAmount());
    }

    private boolean isPlus(Users user) {
        return entitlements.resolvePlan(user).isPlusEquivalent();
    }

    /** Aceita o mes seguinte: um dia 1 sem expediente e pago no fim do mes anterior. */
    private static String confirmableMonth(String month) {
        try {
            YearMonth parsed = YearMonth.parse(month);
            if (parsed.isAfter(YearMonth.now(DateUtils.zoneId).plusMonths(1))) {
                throw new BadRequestException("Erro", "Esse mês ainda não chegou.");
            }
            return parsed.toString();
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Erro", "Mês inválido.");
        }
    }

    private static Users currentUser() {
        return SecurityContextUtils.getCurrentUser();
    }
}
