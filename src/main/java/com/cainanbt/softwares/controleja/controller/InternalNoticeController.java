package com.cainanbt.softwares.controleja.controller;

import com.cainanbt.softwares.controleja.services.push.NoticePublished;
import com.cainanbt.softwares.controleja.utils.SecurityContextUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(InternalNoticeController.PATH)
public class InternalNoticeController {
    public static final String PATH = "/controle_ja_api/v1/notices";
    private static final String VISIBLE = "(n.recipient_id IS NULL OR n.recipient_id = ?)";
    private static final String INBOX = """
            FROM internal_notices n LEFT JOIN internal_notice_reads r
                ON r.notice_id = n.id AND r.user_id = ?
            WHERE """ + " " + VISIBLE;

    private final JdbcTemplate jdbc;

    private final ApplicationEventPublisher events;

    public InternalNoticeController(JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    public enum Type { PROMOTION, RELEASE, SYSTEM, MAINTENANCE, ACCOUNT, LEGAL }

    public record Publish(UUID recipientId, @NotNull Type type,
                          @NotBlank @Size(max = 160) String title,
                          @NotBlank @Size(max = 10000) String body) {}
    public record Notice(UUID id, Type type, String title, String body, long createdAt, boolean read) {}
    public record UnreadCount(long count) {}
    public record Published(UUID id) {}

    @GetMapping
    public List<Notice> list() {
        UUID user = SecurityContextUtils.getCurrentUser().getId();
        return jdbc.query("""
                SELECT n.id, n.type, n.title, n.body, n.created_at, r.notice_id IS NOT NULL AS is_read
                """ + INBOX + " ORDER BY n.created_at DESC, n.id DESC", (rs, row) -> new Notice(
                rs.getObject("id", UUID.class), Type.valueOf(rs.getString("type")), rs.getString("title"),
                rs.getString("body"), rs.getLong("created_at"), rs.getBoolean("is_read")), user, user);
    }

    @GetMapping("/unread-count")
    public UnreadCount count() {
        UUID user = SecurityContextUtils.getCurrentUser().getId();
        return new UnreadCount(jdbc.queryForObject("SELECT count(*) " + INBOX
                + " AND r.notice_id IS NULL", Long.class, user, user));
    }

    @PutMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable UUID id) {
        UUID user = SecurityContextUtils.getCurrentUser().getId();
        // Return a row for both the first and subsequent updates without modifying existing read state.
        var visible = jdbc.query("""
                WITH visible AS (
                    SELECT n.id FROM internal_notices n WHERE n.id = ? AND
                """ + " " + VISIBLE + """
                ), inserted AS (
                    INSERT INTO internal_notice_reads (user_id, notice_id)
                    SELECT ?, id FROM visible
                    ON CONFLICT DO NOTHING
                )
                SELECT id FROM visible
                """, (rs, row) -> rs.getObject("id", UUID.class), id, user, user);
        if (visible.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Aviso não encontrado.");
        }
    }

    @PostMapping
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public Published publish(@Valid @RequestBody Publish request) {
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update("""
                INSERT INTO internal_notices (id, recipient_id, type, title, body, created_at)
                SELECT ?, cast(? AS uuid), ?, ?, ?, ?
                WHERE cast(? AS uuid) IS NULL OR EXISTS (SELECT 1 FROM users WHERE id = ?)
                """, id, request.recipientId(), request.type().name(), request.title().strip(),
                request.body().strip(), System.currentTimeMillis(), request.recipientId(), request.recipientId());
        if (inserted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Destinatário não encontrado.");
        }
        boolean essential = request.type() == Type.ACCOUNT || request.type() == Type.LEGAL;
        events.publishEvent(new NoticePublished(request.recipientId(), essential));
        return new Published(id);
    }
}
