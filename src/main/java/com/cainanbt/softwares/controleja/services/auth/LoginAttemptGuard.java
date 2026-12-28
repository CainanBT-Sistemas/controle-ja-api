package com.cainanbt.softwares.controleja.services.auth;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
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
    private final int maxEntries;
    /** Acessado so por metodos sincronizados, para o teto valer com pedidos simultaneos. */
    private final Map<String, Attempts> entries = new HashMap<>();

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
        this(accountLimit, addressLimit, window, block, maxBlock, clock, MAX_ENTRIES);
    }

    LoginAttemptGuard(int accountLimit, int addressLimit, Duration window, Duration block, Duration maxBlock,
                      Supplier<Instant> clock, int maxEntries) {
        this.maxEntries = maxEntries;
        this.accountLimit = accountLimit;
        this.addressLimit = addressLimit;
        this.window = window;
        this.block = block;
        this.maxBlock = maxBlock;
        this.clock = clock;
    }

    /** Reserva uma tentativa antes de conferir a senha, para que pedidos simultaneos nao furem o limite. */
    public synchronized void acquire(String email, String address) {
        Instant now = clock.get();
        String addressKey = addressKey(address);
        // Endereco bloqueado para aqui, sem criar chave de conta.
        rejectIfBlocked(entries.get(addressKey), now);
        count(accountKey(email, address), accountLimit, now);
        count(addressKey, addressLimit, now);
    }

    /** Senha correta: zera o par conta/endereco e devolve a tentativa do endereco. */
    public synchronized void succeeded(String email, String address) {
        entries.remove(accountKey(email, address));
        entries.computeIfPresent(addressKey(address), (key, attempts) -> {
            Attempts returned = attempts.giveBack(addressLimit);
            return returned.failures() == 0 && returned.strikes() == 0 ? null : returned;
        });
    }

    synchronized int size() {
        return entries.size();
    }

    private String accountKey(String email, String address) {
        return hash("conta:" + email.trim().toLowerCase(Locale.ROOT) + "|" + address);
    }

    private String addressKey(String address) {
        return hash("ip:" + address);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void count(String key, int limit, Instant now) {
        Attempts current = entries.get(key);
        rejectIfBlocked(current, now);
        if (current == null) {
            makeRoom(now);
        }
        Attempts attempts = current == null ? new Attempts(0, now, 0, null, now) : current;
        boolean restart = attempts.blockedUntil() != null || attempts.windowStart().plus(window).isBefore(now);
        int failures = restart ? 1 : attempts.failures() + 1;
        Instant windowStart = restart ? now : attempts.windowStart();
        if (failures < limit) {
            entries.put(key, new Attempts(failures, windowStart, attempts.strikes(), null, now));
            return;
        }
        Duration penalty = block.multipliedBy(1L << Math.min(attempts.strikes(), 10));
        if (penalty.compareTo(maxBlock) > 0) {
            penalty = maxBlock;
        }
        entries.put(key, new Attempts(failures, windowStart, attempts.strikes() + 1, now.plus(penalty), now));
    }

    private void rejectIfBlocked(Attempts attempts, Instant now) {
        if (attempts != null && attempts.blockedUntil() != null && attempts.blockedUntil().isAfter(now)) {
            throw tooManyAttempts();
        }
    }

    /**
     * Teto fixo de entradas. Cheio, saem as esquecidas e depois as sem bloqueio nem janela vigentes.
     * Contador ativo nunca e apagado: sem espaco, a chave nova e recusada.
     */
    private void makeRoom(Instant now) {
        if (entries.size() < maxEntries) {
            return;
        }
        entries.values().removeIf(attempts -> attempts.touched().plus(FORGET_AFTER).isBefore(now));
        if (entries.size() >= maxEntries) {
            entries.values().removeIf(attempts -> !attempts.active(now, window));
        }
        if (entries.size() >= maxEntries) {
            throw tooManyAttempts();
        }
    }

    private static ResponseStatusException tooManyAttempts() {
        return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Muitas tentativas. Aguarde alguns minutos e tente novamente.");
    }

    private record Attempts(int failures, Instant windowStart, int strikes, Instant blockedUntil, Instant touched) {
        boolean active(Instant now, Duration window) {
            return blockedUntil != null ? blockedUntil.isAfter(now) : !windowStart.plus(window).isBefore(now);
        }

        Attempts giveBack(int limit) {
            int remaining = Math.max(0, failures - 1);
            boolean unblock = blockedUntil != null && remaining < limit;
            return new Attempts(remaining, windowStart, unblock ? Math.max(0, strikes - 1) : strikes,
                    unblock ? null : blockedUntil, touched);
        }
    }
}
