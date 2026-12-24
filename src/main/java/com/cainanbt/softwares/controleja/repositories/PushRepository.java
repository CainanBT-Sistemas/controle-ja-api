package com.cainanbt.softwares.controleja.repositories;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class PushRepository {
    public static final int MAX_TOKENS_PER_USER = 10;

    private final JdbcTemplate jdbc;

    public record Preferences(boolean promotions, boolean supportReplies) {}

    /** Um token pertence a um usuario so: o ultimo que registrar. */
    public void saveToken(UUID userId, String token, String platform) {
        long now = System.currentTimeMillis();
        jdbc.update("""
                INSERT INTO push_tokens (id, user_id, token, platform, created_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (token) DO UPDATE
                   SET user_id = EXCLUDED.user_id, platform = EXCLUDED.platform,
                       last_seen_at = EXCLUDED.last_seen_at
                """, UUID.randomUUID(), userId, token, platform, now, now);
        // O token recem-registrado fica em primeiro para nunca sair no corte.
        jdbc.update("""
                DELETE FROM push_tokens WHERE id IN (
                    SELECT id FROM push_tokens WHERE user_id = ?
                     ORDER BY (token = ?) DESC, last_seen_at DESC, id
                    OFFSET ?)
                """, userId, token, MAX_TOKENS_PER_USER);
    }

    public int deleteTokensNotSeenSince(long cutoff) {
        return jdbc.update("DELETE FROM push_tokens WHERE last_seen_at < ?", cutoff);
    }

    public void deleteToken(UUID userId, String token) {
        jdbc.update("DELETE FROM push_tokens WHERE user_id = ? AND token = ?", userId, token);
    }

    public void deleteInvalidToken(String token) {
        jdbc.update("DELETE FROM push_tokens WHERE token = ?", token);
    }

    public void deleteTokensByUser(UUID userId) {
        jdbc.update("DELETE FROM push_tokens WHERE user_id = ?", userId);
    }

    public Preferences preferences(UUID userId) {
        return jdbc.query("SELECT promotions, support_replies FROM push_preferences WHERE user_id = ?",
                        (rs, row) -> new Preferences(rs.getBoolean("promotions"), rs.getBoolean("support_replies")),
                        userId)
                .stream().findFirst().orElse(new Preferences(false, true));
    }

    public void savePreferences(UUID userId, Preferences preferences) {
        jdbc.update("""
                INSERT INTO push_preferences (user_id, promotions, support_replies)
                VALUES (?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE
                   SET promotions = EXCLUDED.promotions, support_replies = EXCLUDED.support_replies
                """, userId, preferences.promotions(), preferences.supportReplies());
    }

    /**
     * Reserva o push do dia de quem aceitou promocoes e tem aparelho, numa instrucao so (sem corrida),
     * e devolve os tokens reservados. Destinatario nulo significa todos.
     */
    public List<String> claimNoticeTokens(UUID recipientId, LocalDate day) {
        return jdbc.queryForList("""
                WITH claimed AS (
                    UPDATE push_preferences p SET last_promotion_on = ?
                      FROM users u
                     WHERE u.id = p.user_id AND u.deleted_at IS NULL
                       AND (cast(? AS uuid) IS NULL OR u.id = cast(? AS uuid))
                       AND p.promotions
                       AND p.last_promotion_on IS DISTINCT FROM ?
                       AND EXISTS (SELECT 1 FROM push_tokens t WHERE t.user_id = u.id)
                    RETURNING p.user_id
                )
                SELECT t.token FROM push_tokens t JOIN claimed c ON c.user_id = t.user_id
                """, String.class, day, recipientId, recipientId, day);
    }

    /** Avisos de conta e legais: todo aparelho do destinatario, sem consumir a cota diaria. */
    public List<String> essentialNoticeTokens(UUID recipientId) {
        return jdbc.queryForList("""
                SELECT t.token FROM push_tokens t
                  JOIN users u ON u.id = t.user_id AND u.deleted_at IS NULL
                 WHERE cast(? AS uuid) IS NULL OR u.id = cast(? AS uuid)
                """, String.class, recipientId, recipientId);
    }

    public List<String> supportReplyTokens(UUID userId) {
        return jdbc.queryForList("""
                SELECT t.token FROM push_tokens t
                  JOIN users u ON u.id = t.user_id AND u.deleted_at IS NULL
                  LEFT JOIN push_preferences p ON p.user_id = t.user_id
                 WHERE t.user_id = ? AND COALESCE(p.support_replies, true)
                """, String.class, userId);
    }
}
