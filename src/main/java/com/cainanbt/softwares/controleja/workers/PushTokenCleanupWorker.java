package com.cainanbt.softwares.controleja.workers;

import com.cainanbt.softwares.controleja.repositories.PushRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Aparelho sem registrar o token ha mais de 90 dias e descartado; o app registra de novo ao abrir. */
@Slf4j
@Component
@RequiredArgsConstructor
public class PushTokenCleanupWorker {
    private static final Duration UNUSED_LIMIT = Duration.ofDays(90);

    private final PushRepository repository;

    @Scheduled(cron = "0 45 4 * * *", zone = "America/Sao_Paulo")
    public void removeStaleTokens() {
        int removed = repository.deleteTokensNotSeenSince(System.currentTimeMillis() - UNUSED_LIMIT.toMillis());
        log.info("push_token_cleanup removed={}", removed);
    }
}
