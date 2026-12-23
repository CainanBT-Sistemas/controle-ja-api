package com.cainanbt.softwares.controleja.services.salary;

import com.cainanbt.softwares.controleja.dtos.salary.SalaryDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryDeductionDTO;
import com.cainanbt.softwares.controleja.dtos.salary.SalaryResponseDTO;
import com.cainanbt.softwares.controleja.entities.GoalSettings;
import com.cainanbt.softwares.controleja.entities.SalaryDeduction;
import com.cainanbt.softwares.controleja.entities.SalaryProfile;
import com.cainanbt.softwares.controleja.entities.SalaryReceipt;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.exceptions.models.ForbiddenException;
import com.cainanbt.softwares.controleja.repositories.GoalSettingsRepository;
import com.cainanbt.softwares.controleja.repositories.SalaryProfileRepository;
import com.cainanbt.softwares.controleja.repositories.SalaryReceiptRepository;
import com.cainanbt.softwares.controleja.services.EntitlementService;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;

/**
 * Cadastro do salario e calculo do liquido, gratis para todos. Historico, comparacao com o que caiu
 * e aviso de Imposto de Renda sao do Plus.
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

    @Transactional(readOnly = true)
    public SalaryResponseDTO get() {
        return response(currentUser(), profiles.findById(currentUser().getId()).orElse(null));
    }

    /** Calculo sem gravar, para o resumo antes de concluir. */
    @Transactional(readOnly = true)
    public SalaryResponseDTO.Breakdown preview(SalaryDTO dto) {
        SalaryProfile profile = new SalaryProfile();
        fill(profile, dto);
        if (!profile.isFixedSalary()) {
            throw new BadRequestException("Erro", "Informe o salário para calcular.");
        }
        return breakdown(profile);
    }

    public SalaryResponseDTO save(SalaryDTO dto) {
        Users user = currentUser();
        SalaryProfile profile = profiles.findById(user.getId()).orElseGet(SalaryProfile::new);
        profile.setUserId(user.getId());
        fill(profile, dto);
        profile.setUpdatedAt(DateUtils.getEpochNow());
        BigDecimal net = profile.isFixedSalary() ? breakdown(profile).net() : null;
        profiles.save(profile);
        // As sugestoes de metas usam o liquido.
        GoalSettings settings = goalSettings.findById(user.getId()).orElseGet(GoalSettings::new);
        settings.setUserId(user.getId());
        settings.setNetSalary(net);
        goalSettings.save(settings);
        return response(user, profile);
    }

    /** Apaga tudo o que foi informado sobre o salario. */
    public void delete() {
        UUID userId = currentUser().getId();
        receipts.deleteByUserId(userId);
        profiles.findById(userId).ifPresent(profiles::delete);
        goalSettings.findById(userId).ifPresent(settings -> settings.setNetSalary(null));
    }

    public SalaryResponseDTO confirm(String month, BigDecimal received) {
        Users user = currentUser();
        if (!isPlus(user)) {
            throw new ForbiddenException("Recurso do Plus", "O histórico do salário faz parte do plano Plus.");
        }
        SalaryProfile profile = profiles.findById(user.getId())
                .filter(SalaryProfile::isFixedSalary)
                .orElseThrow(() -> new BadRequestException("Erro", "Cadastre o salário antes."));
        String reference = pastMonth(month);
        SalaryReceipt receipt = receipts.findByUserIdAndMonth(user.getId(), reference).orElseGet(() -> {
            SalaryReceipt created = new SalaryReceipt();
            created.setId(ID.generate());
            created.setUserId(user.getId());
            created.setMonth(reference);
            created.setExpected(breakdown(profile).net());
            return created;
        });
        receipt.setReceived(received);
        receipts.save(receipt);
        return response(user, profile);
    }

    private static void fill(SalaryProfile profile, SalaryDTO dto) {
        profile.setFixedSalary(dto.fixedSalary());
        profile.getDeductions().clear();
        if (!dto.fixedSalary()) {
            profile.setGrossSalary(null);
            profile.setDependents(0);
            profile.setPayDay(null);
            return;
        }
        if (dto.grossSalary() == null) {
            throw new BadRequestException("Erro", "Informe o salário sem os descontos.");
        }
        profile.setGrossSalary(dto.grossSalary());
        profile.setDependents(dto.dependents() == null ? 0 : dto.dependents());
        profile.setPayDay(dto.payDay());
        if (dto.deductions() != null) {
            dto.deductions().forEach(item -> profile.getDeductions()
                    .add(new SalaryDeduction(item.name().trim(), item.amount())));
        }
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
            return new SalaryResponseDTO(false, null, null, 0, List.of(), null, null, plus, null, List.of());
        }
        List<SalaryDeductionDTO> deductions = profile.getDeductions().stream()
                .map(item -> new SalaryDeductionDTO(item.getName(), item.getAmount())).toList();
        SalaryResponseDTO.Breakdown breakdown = profile.isFixedSalary() ? breakdown(profile) : null;
        SalaryResponseDTO.TaxNotice notice = null;
        List<SalaryResponseDTO.Receipt> history = List.of();
        if (plus && profile.isFixedSalary()) {
            TaxTables.Filing filing = tables.filing();
            BigDecimal annual = profile.getGrossSalary().multiply(BigDecimal.valueOf(12));
            notice = new SalaryResponseDTO.TaxNotice(annual.compareTo(filing.limit()) > 0, annual,
                    filing.limit(), filing.year());
            history = receipts.findTop12ByUserIdOrderByMonthDesc(user.getId()).stream()
                    .map(item -> new SalaryResponseDTO.Receipt(item.getMonth(), item.getExpected(),
                            item.getReceived()))
                    .toList();
        }
        return new SalaryResponseDTO(true, profile.isFixedSalary(), profile.getGrossSalary(),
                profile.getDependents(), deductions, profile.getPayDay(), breakdown, plus, notice, history);
    }

    private boolean isPlus(Users user) {
        return entitlements.resolvePlan(user).isPlusEquivalent();
    }

    private static String pastMonth(String month) {
        try {
            YearMonth parsed = YearMonth.parse(month);
            if (parsed.isAfter(YearMonth.now(DateUtils.zoneId))) {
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
