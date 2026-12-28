package com.cainanbt.softwares.controleja.services.support;

import com.cainanbt.softwares.controleja.configs.AccountActionProperties;
import com.cainanbt.softwares.controleja.entities.SupportTicket;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.repositories.SupportTicketRepository;
import com.cainanbt.softwares.controleja.repositories.UsersRepository;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;

/** Avisa o suporte por e-mail depois do commit. Falha de envio nunca afeta o chamado gravado. */
@Slf4j
@Component
public class SupportMailNotifier {
    private final JavaMailSender mailSender;
    private final AccountActionProperties mailProperties;
    private final SupportTicketRepository tickets;
    private final UsersRepository users;
    private final Executor executor;
    private final String supportEmail;

    public SupportMailNotifier(JavaMailSender mailSender, AccountActionProperties mailProperties,
                               SupportTicketRepository tickets,
                               UsersRepository users, @Qualifier("accountActionExecutor") Executor executor,
                               @Value("${app.config.support.email:controlejasuporte@gmail.com}") String supportEmail) {
        this.mailSender = mailSender;
        this.mailProperties = mailProperties;
        this.tickets = tickets;
        this.users = users;
        this.executor = executor;
        this.supportEmail = supportEmail;
    }

    @TransactionalEventListener
    public void onCreated(SupportTicketCreated event) {
        try {
            executor.execute(() -> sendTicket(event.ticketId()));
        } catch (RuntimeException exception) {
            logFailure(exception);
        }
    }

    /** Envio na propria requisicao, para o app saber se as imagens sairam. */
    public boolean sendImages(SupportTicket ticket, List<SupportImageSanitizer.Image> images) {
        try {
            MimeMessageHelper helper = message(ticket, true);
            helper.setText("Imagens enviadas para este chamado.");
            int index = 1;
            for (SupportImageSanitizer.Image image : images) {
                String extension = image.contentType().equals("image/png") ? ".png" : ".jpg";
                helper.addAttachment("imagem-" + index++ + extension,
                        new ByteArrayResource(image.content()), image.contentType());
            }
            mailSender.send(helper.getMimeMessage());
            return true;
        } catch (MessagingException | RuntimeException exception) {
            logFailure(exception);
            return false;
        }
    }

    private void sendTicket(UUID ticketId) {
        try {
            SupportTicket ticket = tickets.findById(ticketId).orElseThrow();
            MimeMessageHelper helper = message(ticket, false);
            helper.setText(body(ticket));
            mailSender.send(helper.getMimeMessage());
        } catch (MessagingException | RuntimeException exception) {
            logFailure(exception);
        }
    }

    private MimeMessageHelper message(SupportTicket ticket, boolean multipart) throws MessagingException {
        if (!mailProperties.isEmailEnabled() || mailProperties.getSender().isBlank()) {
            throw new IllegalStateException("Support email delivery is disabled");
        }
        MimeMessage message = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, multipart, "UTF-8");
        helper.setFrom(mailProperties.getSender());
        helper.setTo(supportEmail);
        String email = users.findById(ticket.getUserId()).map(Users::getEmail).orElse(null);
        if (email != null) {
            helper.setReplyTo(email);
        }
        helper.setSubject("[Controle Já] " + ticket.getType().label() + " #" + ticket.getNumber() + " - "
                + ticket.getTitle().replaceAll("[\\r\\n]+", " "));
        return helper;
    }

    private String body(SupportTicket ticket) {
        return ticket.getDescription()
                + "\n\nTela: " + (ticket.getScreen() == null ? "-" : ticket.getScreen())
                + "\nVersão: " + ticket.getAppVersion()
                + "\nAmbiente: " + ticket.getEnvironment()
                + "\nPlataforma: " + ticket.getPlatform()
                + "\nUsuário: " + ticket.getUserId();
    }

    private void logFailure(Exception exception) {
        log.error("support_email_delivery_failed exception={}", exception.getClass().getSimpleName());
    }
}
