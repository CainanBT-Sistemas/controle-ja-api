package com.cainanbt.softwares.controleja.integration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GasStationRemovalMigrationIntegrationTest {

    @Test
    void migrationRemovesGasStationLegacyAndPreservesLinkedTransaction() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
            );
            migrate(dataSource, "15");

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            UUID transactionId = insertRefuelLinkedToStation(jdbc);
            String before = jdbc.queryForObject(
                    "SELECT (to_jsonb(t) - 'gas_station_id')::text FROM transactions t "
                            + "WHERE id = ? AND gas_station_id IS NOT NULL",
                    String.class, transactionId
            );

            migrate(dataSource, "16");

            assertEquals(before, jdbc.queryForObject(
                    "SELECT to_jsonb(t)::text FROM transactions t WHERE id = ?",
                    String.class, transactionId
            ));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' "
                            + "AND table_name IN ('gas_stations', 'gas_station_rankings')",
                    Integer.class
            ));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public' "
                            + "AND table_name = 'transactions' AND column_name = 'gas_station_id'",
                    Integer.class
            ));
        }
    }

    private void migrate(DriverManagerDataSource dataSource, String target) {
        Flyway.configure()
                .dataSource(dataSource)
                .target(MigrationVersion.fromVersion(target))
                .load()
                .migrate();
    }

    private UUID insertRefuelLinkedToStation(JdbcTemplate jdbc) {
        UUID userId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID();
        UUID stationId = UUID.randomUUID();
        UUID transactionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (
                    id, username, password, email, enabled, account_non_expired, account_non_locked,
                    credentials_non_expired, role, oauth2user, local_password_enabled, email_verified,
                    session_version, refresh_token_expiry, created_at
                ) VALUES (?, 'User', 'password', 'gas@controleja.test', true, true, true,
                          true, 'USER', false, true, true, 0, 0, 1)
                """, userId);
        jdbc.update("""
                INSERT INTO accounts (
                    id, user_id, type, name, institution, currency, current_balance,
                    calculate_balance, initial_balance, is_default, enabled, created_at
                ) VALUES (?, ?, 'BANK', 'Conta', 'Test', 'BRL', 0, true, 0, false, true, 1)
                """, accountId, userId);
        jdbc.update("""
                INSERT INTO category (
                    id, user_id, name, category_type, enabled, is_sub_category, is_default, created_at
                ) VALUES (?, ?, 'Abastecimento', 'DESPESA', true, false, false, 1)
                """, categoryId, userId);
        jdbc.update("""
                INSERT INTO vehicles (
                    id, user_id, name, brand, model, year, current_odometer, initial_odometer, created_at
                ) VALUES (?, ?, 'Carro', 'Marca', 'Modelo', 2026, 0, 0, 1)
                """, vehicleId, userId);
        jdbc.update("INSERT INTO gas_stations (id, user_id, name, created_at) VALUES (?, ?, 'Posto', 1)",
                stationId, userId);
        jdbc.update("INSERT INTO gas_station_rankings (id, gas_station_id, fuel_type) VALUES (?, ?, 'GASOLINA')",
                UUID.randomUUID(), stationId);
        jdbc.update("""
                INSERT INTO transactions (
                    id, user_id, account_id, category_id, vehicle_id, gas_station_id, date, name,
                    description, type, amount, fixed, paid, enabled, full_tank, current_odometer,
                    liters, fuel_type, efficiency, created_at, updated_at,
                    track_item_receipts, item_receipts_closed, item_receipts_applied_amount
                ) VALUES (?, ?, ?, ?, ?, ?, 1, 'Abastecimento', 'Tanque', 'DESPESA', 250.50, false,
                          true, true, true, 1000.00, 40.5, 'GASOLINA', 10.5, 1, 2, false, false, 0)
                """, transactionId, userId, accountId, categoryId, vehicleId, stationId);
        return transactionId;
    }
}
