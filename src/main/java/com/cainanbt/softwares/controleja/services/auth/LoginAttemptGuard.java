package com.cainanbt.softwares.controleja.services.auth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Freio contra forca bruta no login por senha. Guarda o estado em memoria porque ha um unico servidor;
 * com mais de uma instancia, precisa virar um armazenamento compartilhado.
 */
@Component
public class LoginAttemptGuard {

    private static final int MAX_ENTRIES = 10_000;
    private static final Duration FORGET_AFTER = Duration.ofHours(24);

    private final int accountLimit;
    private final int addressLimit;
    private final Duration window;
    private final Duration block;
    private final Duration maxBlock;
    private final Supplier<Instant> clock;
    private final Map<String, Attempts> entries = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptGuard(
            @Value("${app.config.login-limit.max-attempts:5}") int accountLimit,
            @Value("${app.config.login-limit.ip-max-attempts:30}") int addressLimit,
            @Value("${app.config.login-limit.window-minutes:15}") long windowMinutes,
            @Value("${app.config.login-limit.block-minutes:15}") long blockMinutes,
            @Value("${app.config.login-limit.max-block-minutes:60}") long maxBlockMinutes) {
        this(accountLimit, addressLimit, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(blockMinutes),
                Duration.ofMinutes(maxBlockMinutes), Instant::now);
    }

    LoginAttemptGuard(int accountLimit, int addressLimit, Duration window, Duration block, Duration maxBlock,
                      Supplier<Instant> clock) {
        this.accountLimit = accountLimit;
        this.addressLimit = addressLimit;
        this.window = window;
        this.block = block;
        this.maxBlock = maxBlock;
        this.clock = clock;
    }

    /** Reserva uma tentativa antes de conferir a senha, para que pedidos simultaneos nao furem o limite. */
    public void acquire(String email, String address) {
        Instant now = clock.get();
        forgetOldEntries(now);
        count(accountKey(email, address), accountLimit, now);
        count("ip:" + address, addressLimit, now);
    }

    /** Senha correta: zera o par conta/endereco e devolve a tentativa do endereco. */
    public void succeeded(String email, String address) {
        entries.remove(accountKey(email, address));
        entries.computeIfPresent("ip:" + address, (key, attempts) -> attempts.giveBack(addressLimit));
    }

    private String accountKey(String email, String address) {
        return "conta:" + email.trim().toLowerCase(java.util.Locale.ROOT) + "|" + address;
    }

    private void count(String key, int limit, Instant now) {
        entries.compute(key, (ignored, current) -> {
            Attempts attempts = current == null ? new Attempts(0, now, 0, null, now) : current;
            if (attempts.blockedUntil() != null && attempts.blockedUntil().isAfter(now)) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "Muitas tentativas. Aguarde alguns minutos e tente novamente.");
            }
            boolean restart = attempts.blockedUntil() != null || attempts.windowStart().plus(window).isBefore(now);
            int failures = restart ? 1 : attempts.failures() + 1;
            Instant windowStart = restart ? now : attempts.windowStart();
            if (failures < limit) {
                return new Attempts(failures, windowStart, attempts.strikes(), null, now);
            }
            Duration penalty = block.multipliedBy(1L << Math.min(attempts.strikes(), 10));
            if (penalty.compareTo(maxBlock) > 0) {
                penalty = maxBlock;
            }
            return new Attempts(failures, windowStart, attempts.strikes() + 1, now.plus(penalty), now);
        });
    }

    private void forgetOldEntries(Instant now) {
        if (entries.size() < MAX_ENTRIES) {
            return;
        }
        entries.values().removeIf(attempts -> attempts.touched().plus(FORGET_AFTER).isBefore(now));
        if (entries.size() >= MAX_ENTRIES) {
            entries.values().removeIf(attempts -> attempts.blockedUntil() == null);
        }
    }

    private record Attempts(int failures, Instant windowStart, int strikes, Instant blockedUntil, Instant touched) {
        Attempts giveBack(int limit) {
            int remaining = Math.max(0, failures - 1);
            boolean unblock = blockedUntil != null && remaining < limit;
            return new Attempts(remaining, windowStart, unblock ? Math.max(0, strikes - 1) : strikes,
                    unblock ? null : blockedUntil, touched);
        }
    }
}
