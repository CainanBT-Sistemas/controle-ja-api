package com.cainanbt.softwares.controleja.dtos.support;

import com.cainanbt.softwares.controleja.entities.SupportTicket;
import com.cainanbt.softwares.controleja.enums.SupportTicketStatus;
import com.cainanbt.softwares.controleja.enums.SupportTicketType;

import java.util.UUID;

public record AdminSupportTicketDTO(UUID id, long number, SupportTicketType type, String title,
                                    String description, String screen, SupportTicketStatus status, long createdAt,
                                    String response, Long respondedAt, Owner user, String appVersion,
                                    String environment, String platform,
                                    int attachmentCount) {
    /** E-mail nulo quando a conta esta desativada. */
    public record Owner(UUID id, String email) {
    }

    public static AdminSupportTicketDTO of(SupportTicket ticket, String email) {
        return new AdminSupportTicketDTO(ticket.getId(), ticket.getNumber(), ticket.getType(), ticket.getTitle(),
                ticket.getDescription(), ticket.getScreen(), ticket.getStatus(), ticket.getCreatedAt(),
                ticket.getResponse(), ticket.getRespondedAt(), new Owner(ticket.getUserId(), email),
                ticket.getAppVersion(), ticket.getEnvironment(), ticket.getPlatform(), ticket.getAttachmentCount());
    }
}
