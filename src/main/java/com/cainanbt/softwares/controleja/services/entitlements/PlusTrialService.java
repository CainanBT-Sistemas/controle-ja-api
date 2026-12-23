package com.cainanbt.softwares.controleja.services.entitlements;

import com.cainanbt.softwares.controleja.dtos.responses.PlusTrialDTO;
import com.cainanbt.softwares.controleja.entities.PlusTrial;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.PlusTrialRepository;
import com.cainanbt.softwares.controleja.repositories.UsersRepository;
import com.cainanbt.softwares.controleja.services.EntitlementService;
import com.cainanbt.softwares.controleja.utils.ConstsMessages;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * Teste gratuito do Plus: sem cobranca nem renovacao. Nao altera o plano persistido nem assinaturas.
 */
@Service
public class PlusTrialService {

    private static final Duration ACCOUNT_AGE = Duration.ofDays(3);
    private static final Duration PERIOD = Duration.ofDays(7);
    private static final Duration EXTENSION_WINDOW = Duration.ofHours(24);
    private static final String TITLE = "Teste do Plus";

    private final boolean enabled;
    private final PlusTrialRepository trials;
    private final UsersRepository users;
    private final EntitlementService entitlements;

    public PlusTrialService(
            @Value("${app.config.plus-trial.enabled:false}") boolean enabled,
            PlusTrialRepository trials,
            UsersRepository users,
            EntitlementService entitlements
    ) {
        this.enabled = enabled;
        this.trials = trials;
        this.users = users;
        this.entitlements = entitlements;
    }

    @Transactional(readOnly = true)
    public PlusTrialDTO status(Users principal) {
        Users user = reload(principal.getId());
        return toDTO(user, trials.findById(user.getId()).orElse(null));
    }

    @Transactional
    public PlusTrialDTO activate(Users principal) {
        Users user = lock(principal.getId());
        Instant now = Instant.now();
        PlusTrial trial = trials.findById(user.getId()).orElse(null);
        if (trial != null) {
            if (!trial.getExpiresAt().isAfter(now)) {
                throw refused("O teste do Plus já foi usado nesta conta.");
            }
            return toDTO(user, trial);
        }
        requireOpen(user);
        if (untilAvailable(user).compareTo(Duration.ZERO) > 0) {
            throw refused("O teste do Plus é liberado 3 dias depois da criação da conta.");
        }
        trial = new PlusTrial();
        trial.setUserId(user.getId());
        trial.setStartedAt(now);
        trial.setExpiresAt(now.plus(PERIOD));
        trials.saveAndFlush(trial);
        entitlements.buildForUser(user);
        return toDTO(user, trial);
    }

    @Transactional
    public PlusTrialDTO extend(Users principal) {
        Users user = lock(principal.getId());
        Instant now = Instant.now();
        PlusTrial trial = trials.findById(user.getId()).orElse(null);
        if (trial == null || !trial.getExpiresAt().isAfter(now)) {
            throw refused("Não há teste do Plus em andamento.");
        }
        if (!inExtensionWindow(trial, now)) {
            // Repeticao de uma prorrogacao ja aplicada devolve o estado atual.
            if (trial.getExtendedAt() != null) return toDTO(user, trial);
            throw refused("A prorrogação fica disponível nas últimas 24 horas do teste.");
        }
        requireOpen(user);
        trial.setExpiresAt(trial.getExpiresAt().plus(PERIOD));
        trial.setExtendedAt(now);
        trials.saveAndFlush(trial);
        return toDTO(user, trial);
    }

    private PlusTrialDTO toDTO(Users user, PlusTrial trial) {
        Instant now = Instant.now();
        boolean running = trial != null && trial.getExpiresAt().isAfter(now);
        boolean otherPlus = entitlements.resolveBasePlan(user).isPlusEquivalent();
        boolean open = enabled && !otherPlus;
        Duration wait = untilAvailable(user);
        boolean waiting = wait.compareTo(Duration.ZERO) > 0;
        return new PlusTrialDTO(
                running && !otherPlus,
                trial != null && !running && !otherPlus,
                trial == null ? null : trial.getExpiresAt().toString(),
                open && trial == null && waiting ? now.plus(wait).toString() : null,
                open && trial == null && !waiting,
                open && running && inExtensionWindow(trial, now)
        );
    }

    private void requireOpen(Users user) {
        if (!enabled) {
            throw refused("O período de testes foi encerrado.");
        }
        if (entitlements.resolveBasePlan(user).isPlusEquivalent()) {
            throw refused("Sua conta já tem os benefícios do Plus.");
        }
    }

    private static boolean inExtensionWindow(PlusTrial trial, Instant now) {
        return !trial.getExpiresAt().isAfter(now.plus(EXTENSION_WINDOW));
    }

    private static Duration untilAvailable(Users user) {
        // createdAt usa a mesma base de getEpochNow; comparar os dois evita diferenca de fuso.
        return ACCOUNT_AGE.minusMillis(DateUtils.getEpochNow() - user.getCreatedAt());
    }

    private Users lock(UUID userId) {
        users.lockById(userId);
        return reload(userId);
    }

    private Users reload(UUID userId) {
        return users.findById(userId).orElseThrow(() ->
                new BadRequestException(ConstsMessages.ERROR_TITLE, ConstsMessages.FAILURE_TO_FIND_USER));
    }

    private static BadRequestException refused(String message) {
        return new BadRequestException(TITLE, message);
    }
}
