package com.cainanbt.softwares.controleja.services.push;

import com.cainanbt.softwares.controleja.repositories.PushRepository;
import com.cainanbt.softwares.controleja.services.support.SupportTicketAnswered;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/** Envia o push depois do commit, fora da requisicao. Falha nunca afeta o que foi gravado. */
@Slf4j
@Component
public class PushNotifier {
    private final PushRepository repository;
    private final PushSender sender;
    private final Executor executor;

    public PushNotifier(PushRepository repository, PushSender sender,
                        @Qualifier("pushExecutor") Executor executor) {
        this.repository = repository;
        this.sender = sender;
        this.executor = executor;
    }

    @TransactionalEventListener
    public void onNoticePublished(NoticePublished event) {
        dispatch(PushKind.NOTICE, () -> event.essential()
                ? repository.essentialNoticeTokens(event.recipientId())
                : repository.claimNoticeTokens(event.recipientId(), LocalDate.now(DateUtils.zoneId)));
    }

    @TransactionalEventListener
    public void onTicketAnswered(SupportTicketAnswered event) {
        dispatch(PushKind.SUPPORT, () -> repository.supportReplyTokens(event.userId()));
    }

    public record GoalPush(String token, String body) {
        // toString sobrescrito para o token nunca ir a log.
        @Override
        public String toString() {
            return "GoalPush[]";
        }
    }

    /** Uma tarefa so para o lote: os avisos ja reservados nao disputam a fila. */
    public void sendGoalAlerts(List<GoalPush> pushes) {
        if (pushes.isEmpty()) {
            return;
        }
        try {
            executor.execute(() -> pushes.forEach(push -> deliver(PushKind.GOAL, push.token(),
                    () -> sender.send(push.token(), PushKind.GOAL, push.body()))));
        } catch (RuntimeException exception) {
            logFailure(PushKind.GOAL, exception);
        }
    }

    private void dispatch(PushKind kind, Supplier<List<String>> tokens) {
        try {
            executor.execute(() -> deliver(kind, tokens));
        } catch (RuntimeException exception) {
            logFailure(kind, exception);
        }
    }

    private void deliver(PushKind kind, Supplier<List<String>> tokens) {
        try {
            tokens.get().forEach(token -> deliver(kind, token, () -> sender.send(token, kind)));
        } catch (RuntimeException exception) {
            logFailure(kind, exception);
        }
    }

    private void deliver(PushKind kind, String token, Supplier<PushSender.Result> send) {
        try {
            if (send.get() == PushSender.Result.INVALID_TOKEN) {
                repository.deleteInvalidToken(token);
            }
        } catch (RuntimeException exception) {
            logFailure(kind, exception);
        }
    }

    // So a classe: a mensagem da excecao pode carregar o token.
    private void logFailure(PushKind kind, RuntimeException exception) {
        log.error("push_delivery_failed kind={} exception={}", kind.value(), exception.getClass().getSimpleName());
    }
}
