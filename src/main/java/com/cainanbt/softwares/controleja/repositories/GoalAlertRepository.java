package com.cainanbt.softwares.controleja.repositories;

import com.cainanbt.softwares.controleja.enums.GoalThreshold;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class GoalAlertRepository {
    private final JdbcTemplate jdbc;

    /** Usuarios ativos com limite de gasto, avisos ligados e algum aparelho. */
    public List<UUID> recipients() {
        return jdbc.queryForList("""
                SELECT DISTINCT g.user_id FROM goals g
                  JOIN users u ON u.id = g.user_id AND u.deleted_at IS NULL
                  JOIN goal_settings s ON s.user_id = g.user_id AND s.alerts_enabled
                 WHERE g.type = 'SPENDING_LIMIT'
                   AND EXISTS (SELECT 1 FROM push_tokens t WHERE t.user_id = g.user_id)
                """, UUID.class);
    }

    public List<String> tokens(UUID userId) {
        return jdbc.queryForList("SELECT token FROM push_tokens WHERE user_id = ?", String.class, userId);
    }

    /** Verdadeiro so para quem registrou primeiro este aviso. */
    public boolean claim(UUID goalId, YearMonth month, GoalThreshold threshold) {
        return jdbc.update("""
                INSERT INTO goal_alerts (goal_id, month, threshold) VALUES (?, ?, ?)
                ON CONFLICT DO NOTHING
                """, goalId, month.toString(), threshold.name()) == 1;
    }
}
