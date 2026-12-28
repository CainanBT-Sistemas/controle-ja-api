package com.cainanbt.softwares.controleja.workers;

import com.cainanbt.softwares.controleja.dtos.goals.GoalResponseDTO;
import com.cainanbt.softwares.controleja.enums.GoalStatus;
import com.cainanbt.softwares.controleja.enums.GoalThreshold;
import com.cainanbt.softwares.controleja.enums.GoalType;
import com.cainanbt.softwares.controleja.repositories.GoalAlertRepository;
import com.cainanbt.softwares.controleja.services.goals.GoalService;
import com.cainanbt.softwares.controleja.services.push.PushNotifier;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Avisa uma unica vez por meta, mes e limite, sempre sobre o mes atual. */
@Slf4j
@Component
@RequiredArgsConstructor
public class GoalAlertWorker {
    private final GoalAlertRepository repository;
    private final GoalService goalService;
    private final PushNotifier notifier;

    @Scheduled(fixedDelayString = "${app.goals.alerts.delay-ms:300000}",
            initialDelayString = "${app.goals.alerts.initial-delay-ms:300000}")
    public void sendAlerts() {
        YearMonth month = YearMonth.now(DateUtils.zoneId);
        List<PushNotifier.GoalPush> pushes = new ArrayList<>();
        for (UUID userId : repository.recipients()) {
            try {
                collect(userId, month, pushes);
            } catch (RuntimeException exception) {
                log.error("worker_error category=goal_alert exception={}", exception.getClass().getSimpleName());
            }
        }
        notifier.sendGoalAlerts(pushes);
    }

    private void collect(UUID userId, YearMonth month, List<PushNotifier.GoalPush> pushes) {
        List<String> tokens = repository.tokens(userId);
        for (GoalResponseDTO goal : goalService.progress(userId, month)) {
            if (goal.type() != GoalType.SPENDING_LIMIT || goal.status() == GoalStatus.OK) {
                continue;
            }
            boolean exceeded = goal.status() == GoalStatus.EXCEEDED;
            if (!repository.claim(goal.id(), month, exceeded ? GoalThreshold.EXCEEDED : GoalThreshold.NEAR)) {
                continue;
            }
            // Quem ja estourou nao recebe depois o aviso de "quase no limite".
            if (exceeded) {
                repository.claim(goal.id(), month, GoalThreshold.NEAR);
            }
            String body = exceeded
                    ? "Você estourou o orçamento de " + goal.categoryName()
                    : "Sua meta de " + goal.categoryName() + " está quase no limite";
            tokens.forEach(token -> pushes.add(new PushNotifier.GoalPush(token, body)));
        }
    }
}
