package com.cainanbt.softwares.controleja.services.goals;

import com.cainanbt.softwares.controleja.dtos.goals.GoalDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalResponseDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalSettingsDTO;
import com.cainanbt.softwares.controleja.dtos.goals.GoalSettingsResponseDTO;
import com.cainanbt.softwares.controleja.entities.Accounts;
import com.cainanbt.softwares.controleja.entities.Category;
import com.cainanbt.softwares.controleja.entities.Goal;
import com.cainanbt.softwares.controleja.entities.GoalSettings;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.enums.GoalType;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.exceptions.models.EntityNotFoundException;
import com.cainanbt.softwares.controleja.repositories.AccountsRepository;
import com.cainanbt.softwares.controleja.repositories.CategoryRepository;
import com.cainanbt.softwares.controleja.repositories.FinancialReportRepository;
import com.cainanbt.softwares.controleja.repositories.GoalRepository;
import com.cainanbt.softwares.controleja.repositories.GoalSettingsRepository;
import com.cainanbt.softwares.controleja.repositories.GoalSpendingRepository;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class GoalService {
    private static final BigDecimal ESSENTIALS_RATE = new BigDecimal("0.55");
    private static final BigDecimal SAVING_RATE = new BigDecimal("0.10");
    private static final BigDecimal RESERVE_SALARIES = BigDecimal.valueOf(6);

    private final GoalRepository repository;
    private final GoalSettingsRepository settingsRepository;
    private final GoalSpendingRepository spendingRepository;
    private final FinancialReportRepository reportRepository;
    private final CategoryRepository categoryRepository;
    private final AccountsRepository accountsRepository;

    @Transactional(readOnly = true)
    public List<GoalResponseDTO> list(String month) {
        return progress(currentUserId(), parseMonth(month));
    }

    /** Sem usuario autenticado: tambem usado pelo worker de avisos. */
    @Transactional(readOnly = true)
    public List<GoalResponseDTO> progress(UUID userId, YearMonth month) {
        return progress(userId, month, repository.findAllByUser(userId));
    }

    @Transactional
    public GoalResponseDTO create(GoalDTO dto) {
        Goal goal = new Goal();
        goal.setId(ID.generate());
        goal.setUserId(currentUserId());
        goal.setCreatedAt(DateUtils.getEpochNow());
        return save(goal, dto);
    }

    @Transactional
    public GoalResponseDTO update(UUID id, GoalDTO dto) {
        Goal goal = findMine(id);
        goal.setUpdatedAt(DateUtils.getEpochNow());
        return save(goal, dto);
    }

    @Transactional
    public void delete(UUID id) {
        repository.delete(findMine(id));
    }

    @Transactional(readOnly = true)
    public GoalSettingsResponseDTO settings() {
        UUID userId = currentUserId();
        return toResponse(settingsRepository.findById(userId).orElseGet(GoalSettings::new));
    }

    /** Salario omitido mantem o valor gravado. */
    @Transactional
    public GoalSettingsResponseDTO updateSettings(GoalSettingsDTO dto) {
        UUID userId = currentUserId();
        GoalSettings settings = settingsRepository.findById(userId).orElseGet(GoalSettings::new);
        settings.setUserId(userId);
        if (dto.netSalary() != null) {
            settings.setNetSalary(dto.netSalary());
        }
        settings.setAlertsEnabled(dto.alertsEnabled());
        return toResponse(settingsRepository.save(settings));
    }

    @Transactional
    public void removeSalary() {
        settingsRepository.findById(currentUserId()).ifPresent(settings -> settings.setNetSalary(null));
    }

    private GoalResponseDTO save(Goal goal, GoalDTO dto) {
        List<Goal> others = repository.findAllByUser(goal.getUserId()).stream()
                .filter(other -> !other.getId().equals(goal.getId()))
                .toList();
        boolean reserve = Boolean.TRUE.equals(dto.emergencyReserve());
        if (dto.type() == GoalType.SPENDING_LIMIT) {
            if (dto.categoryId() == null || dto.accountId() != null || reserve) {
                throw invalid("O limite de gasto precisa apenas de uma categoria.");
            }
            goal.setCategory(expenseCategory(dto.categoryId(), goal.getUserId()));
            goal.setAccount(null);
            goal.setTargetDate(null);
            if (others.stream().anyMatch(other -> other.getCategory() != null
                    && other.getCategory().getId().equals(dto.categoryId()))) {
                throw invalid("Já existe uma meta para esta categoria.");
            }
        } else {
            if (dto.accountId() == null || dto.categoryId() != null) {
                throw invalid("A meta de economia precisa apenas de uma conta poupança.");
            }
            goal.setAccount(savingsAccount(dto.accountId(), goal.getUserId()));
            goal.setCategory(null);
            goal.setTargetDate(dto.targetDate());
            if (others.stream().anyMatch(other -> other.getAccount() != null
                    && other.getAccount().getId().equals(dto.accountId()))) {
                throw invalid("Já existe uma meta para esta conta.");
            }
            if (reserve && others.stream().anyMatch(Goal::isEmergencyReserve)) {
                throw invalid("Você já tem uma reserva de emergência.");
            }
        }
        goal.setType(dto.type());
        goal.setName(dto.name() == null || dto.name().isBlank() ? null : dto.name().trim());
        goal.setTargetAmount(dto.targetAmount());
        goal.setEmergencyReserve(reserve);
        try {
            repository.saveAndFlush(goal);
        } catch (DataIntegrityViolationException exception) {
            throw invalid("Já existe uma meta igual a esta.");
        }
        return progress(goal.getUserId(), YearMonth.now(DateUtils.zoneId), List.of(goal)).get(0);
    }

    private List<GoalResponseDTO> progress(UUID userId, YearMonth month, List<Goal> goals) {
        List<UUID> categoryIds = goals.stream()
                .filter(goal -> goal.getType() == GoalType.SPENDING_LIMIT)
                .map(goal -> goal.getCategory().getId())
                .toList();
        Map<UUID, BigDecimal> spent = categoryIds.isEmpty() ? Map.of() : spentByCategory(userId, month, categoryIds);
        LocalDate today = LocalDate.now(DateUtils.zoneId);
        return goals.stream().map(goal -> toResponse(goal, spent, today)).toList();
    }

    private Map<UUID, BigDecimal> spentByCategory(UUID userId, YearMonth month, List<UUID> categoryIds) {
        long start = DateUtils.localDateToEpoch(month.atDay(1));
        long end = DateUtils.localDateToEpoch(month.plusMonths(1).atDay(1)) - 1;
        return GoalCalculator.spentByCategory(month,
                reportRepository.findPaidEntries(userId, start, end),
                spendingRepository.findCardInstallments(userId, categoryIds, end));
    }

    private static GoalResponseDTO toResponse(Goal goal, Map<UUID, BigDecimal> spent, LocalDate today) {
        Category category = goal.getCategory();
        Accounts account = goal.getAccount();
        boolean savings = goal.getType() == GoalType.SAVINGS;
        BigDecimal target = goal.getTargetAmount();
        BigDecimal current = savings
                ? account.getCurrentBalance().max(BigDecimal.ZERO)
                : GoalCalculator.spentOn(spent, category.getId());
        String name = goal.getName() != null ? goal.getName() : savings ? account.getName() : category.getName();
        return new GoalResponseDTO(goal.getId(), goal.getType(), name,
                savings ? null : category.getId(), savings ? null : category.getName(),
                savings ? account.getId() : null, savings ? account.getName() : null,
                target, current, GoalCalculator.percent(current, target),
                GoalCalculator.status(goal.getType(), current, target), goal.getTargetDate(),
                savings ? GoalCalculator.monthlyNeeded(current, target, goal.getTargetDate(), today) : null,
                goal.isEmergencyReserve(), goal.getSortOrder());
    }

    private static GoalSettingsResponseDTO toResponse(GoalSettings settings) {
        BigDecimal salary = settings.getNetSalary();
        return new GoalSettingsResponseDTO(salary, settings.isAlertsEnabled(), salary == null ? null
                : new GoalSettingsResponseDTO.Suggestions(share(salary, ESSENTIALS_RATE), share(salary, SAVING_RATE),
                share(salary, RESERVE_SALARIES)));
    }

    private static BigDecimal share(BigDecimal salary, BigDecimal rate) {
        return salary.multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    private Goal findMine(UUID id) {
        return repository.findByIdAndUserId(id, currentUserId())
                .orElseThrow(() -> new EntityNotFoundException(ConstsMessages.ERROR_TITLE, "Meta não encontrada."));
    }

    private Category expenseCategory(UUID id, UUID userId) {
        return categoryRepository.findByIdAndNotDeleted(id)
                .filter(category -> category.getUser().getId().equals(userId))
                .filter(category -> TransactionType.DESPESA.name().equals(category.getCategoryType()))
                .orElseThrow(() -> invalid("Escolha uma categoria de despesa sua."));
    }

    private Accounts savingsAccount(UUID id, UUID userId) {
        return accountsRepository.findByIdAndNotDeleted(id)
                .filter(account -> account.getUser().getId().equals(userId))
                .filter(account -> account.getType() == AccountType.SAVINGS)
                .orElseThrow(() -> invalid("Escolha uma conta poupança sua."));
    }

    private static YearMonth parseMonth(String month) {
        if (month == null) {
            return YearMonth.now(DateUtils.zoneId);
        }
        try {
            YearMonth parsed = YearMonth.parse(month);
            if (parsed.getYear() >= 2000 && parsed.getYear() <= 2100) {
                return parsed;
            }
        } catch (DateTimeParseException ignored) {
            // cai no erro padrao abaixo
        }
        throw invalid("Informe o mês no formato AAAA-MM.");
    }

    private static BadRequestException invalid(String message) {
        return new BadRequestException(ConstsMessages.ERROR_TITLE, message);
    }

    private static UUID currentUserId() {
        return SecurityContextUtils.getCurrentUser().getId();
    }
}
