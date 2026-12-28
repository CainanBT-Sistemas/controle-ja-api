package com.cainanbt.softwares.controleja.dtos.support;

import com.cainanbt.softwares.controleja.entities.SupportTicket;
import com.cainanbt.softwares.controleja.enums.SupportTicketStatus;
import com.cainanbt.softwares.controleja.enums.SupportTicketType;

import java.util.UUID;

public record SupportTicketDTO(UUID id, long number, SupportTicketType type, String title, String description,
                               String screen, SupportTicketStatus status, long createdAt, String response,
                               Long respondedAt) {
    public static SupportTicketDTO of(SupportTicket ticket) {
        return new SupportTicketDTO(ticket.getId(), ticket.getNumber(), ticket.getType(), ticket.getTitle(),
                ticket.getDescription(), ticket.getScreen(), ticket.getStatus(), ticket.getCreatedAt(),
                ticket.getResponse(), ticket.getRespondedAt());
    }
}
