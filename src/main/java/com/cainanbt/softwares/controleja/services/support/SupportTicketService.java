package com.cainanbt.softwares.controleja.services.support;

import com.cainanbt.softwares.controleja.dtos.support.AdminSupportTicketDTO;
import com.cainanbt.softwares.controleja.dtos.support.CreateSupportTicketDTO;
import com.cainanbt.softwares.controleja.dtos.support.SupportTicketDTO;
import com.cainanbt.softwares.controleja.dtos.support.SupportTicketPageDTO;
import com.cainanbt.softwares.controleja.entities.SupportTicket;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.enums.SupportTicketStatus;
import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import com.cainanbt.softwares.controleja.repositories.SupportTicketRepository;
import com.cainanbt.softwares.controleja.repositories.UsersRepository;
import com.cainanbt.softwares.controleja.utils.ID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
public class SupportTicketService {
    public static final int MAX_IMAGES = 3;
    private static final int MAX_PAGE_SIZE = 100;

    private final SupportTicketRepository tickets;
    private final UsersRepository users;
    private final SupportMailNotifier mail;
    private final SupportImageSanitizer sanitizer;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final int maxTicketsPerHour;

    public SupportTicketService(SupportTicketRepository tickets, SupportMailNotifier mail,
                                UsersRepository users, SupportImageSanitizer sanitizer,
                                ApplicationEventPublisher events, TransactionTemplate transaction,
                                @Value("${app.config.support.max-tickets-per-hour:5}") int maxTicketsPerHour) {
        this.tickets = tickets;
        this.mail = mail;
        this.users = users;
        this.sanitizer = sanitizer;
        this.events = events;
        this.transaction = transaction;
        this.maxTicketsPerHour = maxTicketsPerHour;
    }

    public SupportTicketDTO create(UUID userId, CreateSupportTicketDTO request) {
        return transaction.execute(status -> {
            tickets.lockUser(userId);
            long now = System.currentTimeMillis();
            if (tickets.countByUserIdAndCreatedAtGreaterThan(userId, now - Duration.ofHours(1).toMillis())
                    >= maxTicketsPerHour) {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                        "Você atingiu o limite de chamados. Tente novamente mais tarde.");
            }
            SupportTicket ticket = tickets.saveAndFlush(SupportTicket.builder()
                    .id(ID.generate())
                    .userId(userId)
                    .type(request.type())
                    .title(request.title().strip())
                    .description(request.description().strip())
                    .screen(request.screen() == null || request.screen().isBlank() ? null : request.screen().strip())
                    .appVersion(request.appVersion().strip())
                    .environment(request.environment().strip())
                    .platform(request.platform().strip())
                    .status(SupportTicketStatus.ABERTO)
                    .createdAt(now)
                    .build());
            events.publishEvent(new SupportTicketCreated(ticket.getId()));
            return SupportTicketDTO.of(ticket);
        });
    }

    public List<SupportTicketDTO> listOwn(UUID userId) {
        return tickets.findByUserIdOrderByCreatedAtDescNumberDesc(userId).stream()
                .map(SupportTicketDTO::of).toList();
    }

    /**
     * Envia as imagens ao suporte e descarta; so o total fica gravado. A vaga e reservada antes do envio
     * (concorrencia) e devolvida se o e-mail nao sair, para o app poder reenviar.
     */
    public void attach(UUID userId, UUID ticketId, List<byte[]> files) {
        if (files.isEmpty() || files.size() > MAX_IMAGES) {
            throw tooManyImages();
        }
        // Confere dono e total antes de gastar CPU com as imagens, e de novo na reserva.
        SupportTicket ticket = tickets.findByIdAndUserId(ticketId, userId)
                .orElseThrow(SupportTicketService::notFound);
        if (ticket.getAttachmentCount() + files.size() > MAX_IMAGES) {
            throw tooManyImages();
        }
        List<SupportImageSanitizer.Image> images = files.stream().map(sanitizer::sanitize).toList();
        transaction.executeWithoutResult(status -> {
            if (tickets.reserveAttachments(ticketId, images.size(), MAX_IMAGES) == 0) {
                throw tooManyImages();
            }
        });
        boolean sent = false;
        try {
            sent = mail.sendImages(ticket, images);
        } finally {
            if (!sent) {
                transaction.executeWithoutResult(status -> tickets.releaseAttachments(ticketId, images.size()));
            }
        }
        if (!sent) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "As imagens não foram enviadas. O chamado está salvo; tente reenviar mais tarde.");
        }
    }

    public SupportTicketPageDTO page(SupportTicketStatus status, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, MAX_PAGE_SIZE)),
                Sort.by(Sort.Direction.DESC, "createdAt", "number"));
        Page<SupportTicket> result = status == null
                ? tickets.findAll(pageable)
                : tickets.findByStatus(status, pageable);
        return new SupportTicketPageDTO(result.map(SupportTicketDTO::of).getContent(), pageable.getPageNumber(),
                pageable.getPageSize(), result.getTotalElements(), result.getTotalPages());
    }

    public AdminSupportTicketDTO find(UUID ticketId) {
        return adminView(tickets.findById(ticketId).orElseThrow(SupportTicketService::notFound));
    }

    public AdminSupportTicketDTO answer(UUID ticketId, String response) {
        return transaction.execute(status -> {
            SupportTicket ticket = tickets.findById(ticketId).orElseThrow(SupportTicketService::notFound);
            ticket.setResponse(response.strip());
            ticket.setRespondedAt(System.currentTimeMillis());
            ticket.setStatus(SupportTicketStatus.RESPONDIDO);
            events.publishEvent(new SupportTicketAnswered(ticketId, ticket.getUserId()));
            return adminView(ticket);
        });
    }

    public AdminSupportTicketDTO changeStatus(UUID ticketId, SupportTicketStatus newStatus) {
        return transaction.execute(status -> {
            SupportTicket ticket = tickets.findById(ticketId).orElseThrow(SupportTicketService::notFound);
            ticket.setStatus(newStatus);
            return adminView(ticket);
        });
    }

    private AdminSupportTicketDTO adminView(SupportTicket ticket) {
        String email = users.findById(ticket.getUserId()).map(Users::getEmail).orElse(null);
        return AdminSupportTicketDTO.of(ticket, email);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Chamado não encontrado.");
    }

    private static BadRequestException tooManyImages() {
        return new BadRequestException("Imagem inválida",
                "Cada chamado aceita de 1 a " + MAX_IMAGES + " imagens no total.");
    }
}
