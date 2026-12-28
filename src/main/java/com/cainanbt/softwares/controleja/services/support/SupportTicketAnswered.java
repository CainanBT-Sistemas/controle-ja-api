package com.cainanbt.softwares.controleja.services.support;

import java.util.UUID;

/** Ponto de extensao para o push de resposta a chamado (FEAT-NOTIF-002). */
public record SupportTicketAnswered(UUID ticketId, UUID userId) {
}
