package com.cainanbt.softwares.controleja.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EntitlementMigrationIntegrationTest {

    @Test
    void migrationAddsSafeEntitlementDefaultsWithoutRestrictingExistingData() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
            );
            Flyway.configure()
                    .dataSource(dataSource)
                    .target(MigrationVersion.fromVersion("8"))
                    .load()
                    .migrate();

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            UUID userId = UUID.randomUUID();
            UUID testerId = UUID.randomUUID();
            insertUser(jdbc, userId);
            UUID housing = UUID.randomUUID();
            UUID vehicle = UUID.randomUUID();
            insertCategory(jdbc, userId, housing, null, "Moradia", true);
            insertCategory(jdbc, userId, vehicle, null, "Veículo", true);
            insertCategory(jdbc, userId, UUID.randomUUID(), housing, "Internet", false);
            jdbc.update(
                    "INSERT INTO closed_test_testers "
                            + "(id, email, normalized_email, enabled, created_at) VALUES (?, ?, ?, true, 1)",
                    testerId,
                    "tester@controleja.test",
                    "tester@controleja.test"
            );

            Flyway.configure().dataSource(dataSource).load().migrate();

            assertEquals(2, jdbc.queryForObject(
                    "SELECT count(*) FROM category WHERE sub_category_id = ? AND is_default "
                            + "AND name IN ('Água', 'Luz')",
                    Integer.class, housing
            ));
            assertEquals(1, jdbc.queryForObject(
                    "SELECT count(*) FROM category WHERE sub_category_id = ? AND is_default "
                            + "AND name = 'Peças e acessórios'",
                    Integer.class, vehicle
            ));
            assertEquals(false, jdbc.queryForObject(
                    "SELECT is_default FROM category WHERE sub_category_id = ? AND name = 'Internet'",
                    Boolean.class, housing
            ));

            assertEquals("FREE", jdbc.queryForObject(
                    "SELECT plan FROM users WHERE id = ?",
                    String.class,
                    userId
            ));
            assertEquals(0L, jdbc.queryForObject(
                    "SELECT entitlement_version FROM users WHERE id = ?",
                    Long.class,
                    userId
            ));
            assertEquals("TESTER_PLUS", jdbc.queryForObject(
                    "SELECT profile FROM closed_test_testers WHERE id = ?",
                    String.class,
                    testerId
            ));
            for (String table : new String[]{"accounts", "credit_cards", "category", "vehicles"}) {
                assertEquals("false", jdbc.queryForObject(
                        "SELECT column_default FROM information_schema.columns "
                                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = 'plan_restricted'",
                        String.class,
                        table
                ));
            }
        }
    }

    private void insertCategory(JdbcTemplate jdbc, UUID userId, UUID id, UUID parent, String name, boolean system) {
        jdbc.update("""
                INSERT INTO category
                    (id, user_id, sub_category_id, name, category_type, enabled, is_default, is_sub_category, created_at)
                VALUES (?, ?, ?, ?, 'DESPESA', true, ?, ?, 1)
                """, id, userId, parent, name, system, parent != null);
    }

    private void insertUser(JdbcTemplate jdbc, UUID id) {
        jdbc.update(
                "INSERT INTO users (id, username, password, email, enabled, account_non_expired, "
                        + "account_non_locked, credentials_non_expired, role, oauth2user, "
                        + "local_password_enabled, email_verified, session_version, refresh_token_expiry, created_at) "
                        + "VALUES (?, 'User', 'password', ?, true, true, true, true, 'USER', false, "
                        + "true, true, 0, 0, 1)",
                id,
                "user-" + id + "@controleja.test"
        );
    }
}
