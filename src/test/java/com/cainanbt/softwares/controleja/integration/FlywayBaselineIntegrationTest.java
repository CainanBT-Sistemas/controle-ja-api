package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.ControlejaApplication;
import com.cainanbt.softwares.controleja.dtos.AccountDTO;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.enums.AccountType;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import jakarta.persistence.EntityManagerFactory;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationState;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlywayBaselineIntegrationTest {

    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("controleja_flyway")
                    .withUsername("controleja")
                    .withPassword("controleja");

    private static final Set<String> DOMAIN_TABLES = Set.of(
            "internal_notices",
            "internal_notice_reads",
            "support_tickets",
            "push_tokens",
            "push_preferences",
            "users",
            "accounts",
            "category",
            "credit_cards",
            "vehicles",
            "recurrence_rules",
            "transactions",
            "transaction_item_receipts",
            "invoicess",
            "installment_plan",
            "closed_test_testers",
            "account_action_tokens",
            "billing_purchases",
            "billing_events",
            "plus_trials",
            "goals",
            "goal_settings",
            "goal_alerts",
            "salary_profiles",
            "salary_deductions",
            "salary_receipts",
            "salary_entries"
    );

    private static final Map<String, Set<String>> EXPECTED_COLUMNS = expectedColumns();

    private static final Set<String> EXPECTED_FOREIGN_KEYS = Set.of(
            "internal_notices_recipient_id_fkey",
            "support_tickets_user_id_fkey",
            "push_tokens_user_id_fkey",
            "push_preferences_user_id_fkey",
            "internal_notice_reads_notice_id_fkey",
            "internal_notice_reads_user_id_fkey",
            "fk_accounts_user",
            "fk_category_parent",
            "fk_category_user",
            "fk_credit_cards_account",
            "fk_credit_cards_user",
            "fk_vehicles_user", "fk_vehicles_default_account", "fk_vehicles_default_card",
            "fk_recurrence_rules_account",
            "fk_recurrence_rules_category",
            "fk_recurrence_rules_target_account",
            "fk_recurrence_rules_user",
            "fk_transactions_account",
            "fk_transactions_category",
            "fk_transactions_credit_card",
            "fk_transactions_parent",
            "fk_transactions_recurrence_rule",
            "fk_transactions_user",
            "fk_transactions_vehicle",
            "fk_invoicess_credit_card",
            "fk_invoicess_transaction",
            "fk_invoicess_user",
            "fk_transactions_target_invoice",
            "transaction_item_receipts_owner_id_fkey",
            "trips_user_id_fkey",
            "transaction_item_receipts_user_id_fkey",
            "transaction_item_receipts_account_id_fkey",
            "transaction_item_receipts_movement_id_fkey",
            "fk_installment_plan_invoice",
            "fk_installment_plan_user",
            "fk_installment_advanced_from_invoice",
            "fk_account_action_tokens_user",
            "fk_billing_purchases_user",
            "fk_plus_trials_user",
            "fk_goals_user",
            "fk_goals_category",
            "fk_goals_account",
            "fk_goal_settings_user",
            "fk_goal_alerts_goal",
            "fk_salary_profiles_user",
            "fk_salary_deductions_profile",
            "fk_salary_receipts_user",
            "fk_salary_entries_user"
    );

    private static final Set<String> EXPECTED_INDEXES = Set.of(
            "idx_internal_notices_recipient_date",
            "idx_support_tickets_user_date",
            "idx_support_tickets_status_date",
            "idx_push_tokens_user",
            "idx_internal_notice_reads_notice",
            "idx_users_email_deleted",
            "idx_users_enabled_locked_deleted",
            "idx_accounts_user_deleted_type",
            "idx_accounts_user_name_type_deleted",
            "idx_category_user_deleted_type",
            "idx_category_parent_deleted",
            "idx_category_user_name_deleted",
            "idx_credit_cards_user_deleted",
            "idx_credit_cards_account_deleted",
            "idx_vehicles_user_deleted",
            "idx_vehicles_user_plate_deleted",
            "idx_recurrence_user_status_deleted",
            "idx_recurrence_status_deleted",
            "idx_recurrence_account_deleted",
            "idx_transactions_user_deleted_date",
            "idx_transactions_user_type_paid_date",
            "idx_transactions_recurrence_paid_date",
            "idx_transactions_parent_deleted",
            "idx_transactions_vehicle_date",
            "idx_transactions_credit_card_date",
            "idx_transactions_target_invoice",
            "idx_transaction_receipt_owner",
            "idx_item_receipt_owner",
            "idx_trips_user",
            "idx_invoices_user_expiration_deleted",
            "idx_invoices_user_card_expiration",
            "idx_invoices_card_month_year",
            "idx_invoices_user_paid_amount_expiration",
            "idx_installments_invoice_user_deleted_date",
            "idx_installments_purchase_user_deleted",
            "idx_installments_user_date_deleted",
            "idx_installments_invoice_paid_amount",
            "idx_installments_advance_operation",
            "idx_closed_test_testers_normalized_enabled",
            "idx_account_action_email_purpose_created",
            "idx_account_action_ip_created",
            "idx_installment_plan_purge_deleted_id",
            "idx_transactions_purge_deleted_id",
            "idx_invoicess_purge_deleted_id",
            "idx_recurrence_rules_purge_deleted_id",
            "idx_credit_cards_purge_deleted_id",
            "idx_vehicles_purge_deleted_id",
            "idx_category_purge_deleted_id",
            "idx_accounts_purge_deleted_id",
            "idx_users_deleted_id",
            "idx_accounts_plan_limits",
            "idx_credit_cards_plan_limits",
            "idx_category_plan_limits",
            "idx_vehicles_plan_limits",
            "idx_billing_purchases_user"
    );

    @BeforeAll
    static void startPostgres() {
        POSTGRES.start();
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void shouldCreateValidateUseAndReuseTheSchemaWithoutReapplyingMigrations() {
        UUID userId;
        long historyInstalledRank;
        long historyInstalledOn;

        try (ConfigurableApplicationContext firstContext = startApplication()) {
            configureRestAssured(firstContext);
            JdbcTemplate jdbc = firstContext.getBean(JdbcTemplate.class);
            Flyway flyway = firstContext.getBean(Flyway.class);

            assertMigrationAppliedSuccessfully(flyway, jdbc);
            assertJpaRecognizesAllEntities(firstContext);
            assertSchemaObjects(jdbc);

            userId = registerAndAssertDefaultData(jdbc);
            String token = login();
            performAuthenticatedAccountCrud(token);

            historyInstalledRank = jdbc.queryForObject(
                    "SELECT installed_rank FROM flyway_schema_history WHERE version = '2'",
                    Long.class
            );
            historyInstalledOn = jdbc.queryForObject(
                    "SELECT EXTRACT(EPOCH FROM installed_on)::bigint "
                            + "FROM flyway_schema_history WHERE version = '2'",
                    Long.class
            );
        }

        try (ConfigurableApplicationContext secondContext = startApplication()) {
            JdbcTemplate jdbc = secondContext.getBean(JdbcTemplate.class);
            Flyway flyway = secondContext.getBean(Flyway.class);

            assertMigrationAppliedSuccessfully(flyway, jdbc);
            assertEquals(
                    historyInstalledRank,
                    jdbc.queryForObject(
                            "SELECT installed_rank FROM flyway_schema_history WHERE version = '2'",
                            Long.class
                    )
            );
            assertEquals(
                    historyInstalledOn,
                    jdbc.queryForObject(
                            "SELECT EXTRACT(EPOCH FROM installed_on)::bigint "
                                    + "FROM flyway_schema_history WHERE version = '2'",
                            Long.class
                    )
            );
            assertEquals(
                    1,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM users WHERE id = ?",
                            Integer.class,
                            userId
                    )
            );
            assertEquals(
                    1,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM accounts WHERE user_id = ? AND is_default = true",
                            Integer.class,
                            userId
                    )
            );
            assertEquals(
                    87,
                    jdbc.queryForObject(
                            "SELECT COUNT(*) FROM category WHERE user_id = ? AND is_default = true",
                            Integer.class,
                            userId
                    )
            );
        }
    }

    private ConfigurableApplicationContext startApplication() {
        return new SpringApplicationBuilder(ControlejaApplication.class)
                .run(
                        "--spring.profiles.active=homolog",
                        "--server.port=0",
                        "--DB_URL=" + POSTGRES.getJdbcUrl(),
                        "--DB_USERNAME=" + POSTGRES.getUsername(),
                        "--DB_PASSWORD=" + POSTGRES.getPassword(),
                        "--GOOGLE_CLIENT_ID=test-client.apps.googleusercontent.com",
                        "--GOOGLE_CLIENT_SECRET=test-secret",
                        "--JWT_SECRET=flyway-test-secret-that-is-long-enough-for-hmac",
                        "--app.config.account-action.pepper=flyway-test-pepper"
                );
    }

    private void configureRestAssured(ConfigurableApplicationContext context) {
        ServletWebServerApplicationContext webContext =
                (ServletWebServerApplicationContext) context;
        RestAssured.port = webContext.getWebServer().getPort();
        RestAssured.basePath = "/controle_ja_api/v1";
    }

    private void assertMigrationAppliedSuccessfully(Flyway flyway, JdbcTemplate jdbc) {
        MigrationInfo current = flyway.info().current();
        assertNotNull(current);
        assertEquals("31", current.getVersion().getVersion());
        assertEquals(MigrationState.SUCCESS, current.getState());
        assertEquals(
                31,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM flyway_schema_history "
                                + "WHERE version IN ('1', '2', '3', '4', '5', '6', '7', '8', '9', '10', '11', '12', '13', '14', '15', '16', '17', '18', '19', '20', '21', '22', '23', '24', '25', '26', '27', '28', '29', '30', '31') AND success = true",
                        Integer.class
                )
        );
    }

    /** Regras da V21 que o schema gerado pelo Hibernate nos demais testes nao tem. */
    private void assertGoalConstraints(JdbcTemplate jdbc) {
        assertEquals(5, jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' AND delete_rule = 'CASCADE' "
                        + "AND (constraint_name LIKE 'fk_goals_%' OR constraint_name LIKE 'fk_goal_%')",
                Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM pg_indexes WHERE indexname = 'uk_goals_emergency_reserve' "
                        + "AND indexdef LIKE 'CREATE UNIQUE INDEX%WHERE emergency_reserve'",
                Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.check_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'ck_goals_type'",
                Integer.class));
    }

    private void assertJpaRecognizesAllEntities(ConfigurableApplicationContext context) {
        EntityManagerFactory entityManagerFactory =
                context.getBean(EntityManagerFactory.class);
        Set<String> entityNames = entityManagerFactory.getMetamodel().getEntities().stream()
                .map(entity -> entity.getJavaType().getSimpleName())
                .collect(Collectors.toSet());

        assertEquals(
                Set.of(
                        "Users",
                        "PlusTrial",
                        "SalaryProfile",
                        "SalaryReceipt",
                        "SalaryEntry",
                        "Goal",
                        "GoalSettings",
                        "GoalAlert",
                        "Accounts",
                        "Category",
                        "CreditCard",
                        "Vehicle",
                        "RecurrenceRule",
                        "Transactions",
                        "TransactionItemReceipt",
                        "Trip",
                        "Invoices",
                        "InstallmentPlan",
                        "ClosedTestTester",
                        "AccountActionToken",
                        "BillingPurchase",
                        "BillingEvent",
                        "SupportTicket",
                        "PushToken",
                        "PushPreference"
                ),
                entityNames
        );
    }

    private void assertSchemaObjects(JdbcTemplate jdbc) {
        Set<String> tables = Set.copyOf(jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = 'public'",
                String.class
        ));
        assertTrue(tables.containsAll(DOMAIN_TABLES));
        assertTrue(tables.contains("flyway_schema_history"));

        EXPECTED_COLUMNS.forEach((table, expectedColumns) -> {
            Set<String> actualColumns = Set.copyOf(jdbc.queryForList(
                    "SELECT column_name FROM information_schema.columns "
                            + "WHERE table_schema = 'public' AND table_name = ?",
                    String.class,
                    table
            ));
            assertEquals(expectedColumns, actualColumns, "Columns differ for " + table);
        });

        Set<String> foreignKeys = Set.copyOf(jdbc.queryForList(
                "SELECT constraint_name FROM information_schema.table_constraints "
                        + "WHERE constraint_schema = 'public' "
                        + "AND constraint_type = 'FOREIGN KEY'",
                String.class
        ));
        assertEquals(EXPECTED_FOREIGN_KEYS, foreignKeys);

        assertEquals("CASCADE", jdbc.queryForObject(
                "SELECT delete_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'fk_billing_purchases_user'",
                String.class
        ));
        assertEquals("CASCADE", jdbc.queryForObject(
                "SELECT delete_rule FROM information_schema.referential_constraints "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'fk_plus_trials_user'",
                String.class
        ));
        assertEquals("fingerprint", jdbc.queryForObject(
                "SELECT column_name FROM information_schema.key_column_usage "
                        + "WHERE constraint_schema = 'public' AND constraint_name = 'uq_billing_purchases_fingerprint'",
                String.class
        ));

        assertGoalConstraints(jdbc);

        Set<String> indexes = Set.copyOf(jdbc.queryForList(
                "SELECT indexname FROM pg_indexes "
                        + "WHERE schemaname = 'public' AND indexname LIKE 'idx_%'",
                String.class
        ));
        assertEquals(EXPECTED_INDEXES, indexes);

        assertEquals(
                "NO",
                jdbc.queryForObject(
                        "SELECT is_nullable FROM information_schema.columns "
                                + "WHERE table_schema = 'public' "
                                + "AND table_name = 'accounts' "
                                + "AND column_name = 'current_balance'",
                        String.class
                )
        );
        assertEquals(
                "38",
                jdbc.queryForObject(
                        "SELECT numeric_precision::text FROM information_schema.columns "
                                + "WHERE table_schema = 'public' "
                                + "AND table_name = 'accounts' "
                                + "AND column_name = 'current_balance'",
                        String.class
                )
        );
        assertEquals(
                "2",
                jdbc.queryForObject(
                        "SELECT numeric_scale::text FROM information_schema.columns "
                                + "WHERE table_schema = 'public' "
                                + "AND table_name = 'accounts' "
                                + "AND column_name = 'current_balance'",
                        String.class
                )
        );
        assertEquals(
                "false",
                jdbc.queryForObject(
                        "SELECT column_default FROM information_schema.columns "
                                + "WHERE table_schema = 'public' "
                                + "AND table_name = 'accounts' "
                                + "AND column_name = 'is_default'",
                        String.class
                )
        );
    }

    private UUID registerAndAssertDefaultData(JdbcTemplate jdbc) {
        InsertUpdateUserDTO user = new InsertUpdateUserDTO();
        user.setUsername("flyway_user");
        user.setEmail("flyway@controleja.local");
        user.setPassword("123456");

        String userId = given()
                .contentType(ContentType.JSON)
                .body(user)
                .when().post("/users/register")
                .then()
                .statusCode(200)
                .body("id", notNullValue())
                .extract().path("id");
        jdbc.update("UPDATE users SET email_verified = true WHERE id = ?::uuid", userId);

        UUID id = UUID.fromString(userId);
        assertEquals(
                1,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM accounts WHERE user_id = ? "
                                + "AND name = 'Minha Carteira' AND is_default = true",
                        Integer.class,
                        id
                )
        );
        assertEquals(
                87,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM category WHERE user_id = ? AND is_default = true",
                        Integer.class,
                        id
                )
        );
        assertEquals(
                1,
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM category "
                                + "WHERE user_id = ? AND category_type = 'TRANSFERENCIA' "
                                + "AND is_default = true AND enabled = true AND deleted_at IS NULL",
                        Integer.class,
                        id
                )
        );
        return id;
    }

    private String login() {
        UserLoginDTO login = UserLoginDTO.builder()
                .email("flyway@controleja.local")
                .password("123456")
                .build();

        return given()
                .contentType(ContentType.JSON)
                .body(login)
                .when().post("/auth")
                .then()
                .statusCode(200)
                .body("tokens.accessToken", notNullValue())
                .body("tokens.refreshToken", notNullValue())
                .extract().path("tokens.accessToken");
    }

    private void performAuthenticatedAccountCrud(String token) {
        AccountDTO account = new AccountDTO();
        account.setName("Conta Flyway");
        account.setType(AccountType.BANK);
        account.setInitialBalance(BigDecimal.ZERO);
        account.setInstitution("Banco Teste");
        account.setCalculateBalance(true);

        String accountId = given()
                .header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON)
                .body(account)
                .when().post("/accounts")
                .then()
                .statusCode(200)
                .body("id", notNullValue())
                .extract().path("id");

        given()
                .header("Authorization", "Bearer " + token)
                .when().get("/accounts")
                .then()
                .statusCode(200)
                .body("$", hasSize(greaterThanOrEqualTo(2)));

        account.setName("Conta Flyway Atualizada");
        given()
                .header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON)
                .body(account)
                .when().put("/accounts/" + accountId)
                .then()
                .statusCode(200)
                .body("name", is("Conta Flyway Atualizada"));

        given()
                .header("Authorization", "Bearer " + token)
                .when().delete("/accounts/" + accountId)
                .then()
                .statusCode(200);
    }

    private static Map<String, Set<String>> expectedColumns() {
        Map<String, Set<String>> columns = new LinkedHashMap<>();
        columns.put("billing_purchases", Set.of(
                "id", "version", "user_id", "fingerprint", "encrypted_token", "package_name", "product_id",
                "base_plan_id", "order_id", "official_state", "subscription", "active", "acknowledged", "starts_at",
                "expires_at", "verified_at", "auto_renew", "linked_fingerprint", "superseded", "created_at"
        ));
        columns.put("goals", Set.of("id", "user_id", "type", "category_id", "account_id", "name", "target_amount",
                "target_date", "emergency_reserve", "sort_order", "created_at", "updated_at"));
        columns.put("goal_settings", Set.of("user_id", "net_salary", "alerts_enabled"));
        columns.put("salary_profiles", Set.of("user_id", "fixed_salary", "gross_salary", "dependents", "first_day", "pay_count",
                "second_day", "first_day_type", "second_day_type", "advance_percent", "first_amount", "second_amount",
                "launch_account_id", "updated_at"));
        columns.put("salary_entries", Set.of("id", "user_id", "reference_month", "part", "transaction_id"));
        columns.put("salary_deductions", Set.of("user_id", "position", "name", "amount"));
        columns.put("salary_receipts", Set.of("id", "user_id", "reference_month", "part", "expected_amount",
                "received_amount"));
        columns.put("goal_alerts", Set.of("goal_id", "month", "threshold"));
        columns.put("plus_trials", Set.of("user_id", "started_at", "expires_at", "extended_at"));
        columns.put("billing_events", Set.of(
                "id", "fingerprint", "type", "received_at", "processed_at", "status", "error_code"
        ));
        columns.put("users", Set.of(
                "account_non_expired",
                "account_non_locked",
                "credentials_non_expired",
                "enabled",
                "oauth2user",
                "local_password_enabled",
                "email_verified",
                "entitlement_version",
                "entitlement_touched_at",
                "session_version",
                "created_at",
                "deleted_at",
                "refresh_token_expiry",
                "updated_at",
                "id",
                "email",
                "last_ip",
                "last_user_agent",
                "oauth2provider",
                "oauth2provider_id",
                "password",
                "refresh_token",
                "role",
                "plan",
                "username"
        ));
        columns.put("account_action_tokens", Set.of(
                "attempts",
                "max_attempts",
                "consumed_at",
                "created_at",
                "expires_at",
                "invalidated_at",
                "version",
                "id",
                "user_id",
                "code_digest",
                "email_hash",
                "ip_hash",
                "purpose"
        ));
        columns.put("accounts", Set.of(
                "calculate_balance",
                "current_balance",
                "enabled",
                "initial_balance",
                "is_main",
                "sort_order",
                "is_default",
                "plan_restricted",
                "created_at",
                "deleted_at",
                "updated_at",
                "id",
                "user_id",
                "color",
                "currency",
                "icon",
                "institution",
                "name",
                "type"
        ));
        columns.put("category", Set.of(
                "enabled",
                "is_default",
                "is_sub_category",
                "plan_restricted",
                "created_at",
                "deleted_at",
                "updated_at",
                "id",
                "sub_category_id",
                "user_id",
                "category_type",
                "color",
                "icon",
                "name"
        ));
        columns.put("credit_cards", Set.of(
                "best_day",
                "close_day",
                "current_limit",
                "sort_order",
                "enabled",
                "plan_restricted",
                "total_limit",
                "created_at",
                "deleted_at",
                "updated_at",
                "account_id",
                "id",
                "user_id",
                "color",
                "description",
                "icon",
                "name"
        ));
        columns.put("vehicles", Set.of(
                "avg_km_per_liter_ethanol",
                "avg_km_per_liter_gasoline",
                "current_odometer",
                "initial_odometer",
                "default_account_id", "default_card_id", "tank_capacity",
                "plan_restricted",
                "year",
                "created_at",
                "deleted_at",
                "updated_at",
                "id",
                "user_id",
                "brand",
                "model",
                "name",
                "plate"
        ));
        columns.put("recurrence_rules", Set.of(
                "base_amount",
                "created_at",
                "deleted_at",
                "end_date",
                "start_date",
                "updated_at",
                "account_id",
                "category_id",
                "id",
                "target_account_id",
                "user_id",
                "description",
                "frequency",
                "name",
                "status",
                "type"
        ));
        columns.put("transactions", Set.of(
                "track_item_receipts",
                "item_receipts_closed",
                "item_receipt_owner_id",
                "item_receipts_applied_amount",
                "amount",
                "original_amount",
                "interest_amount",
                "fine_amount",
                "surcharge_amount",
                "discount_amount",
                "items",
                "items_base_amount",
                "previous_settlement",
                "current_odometer",
                "efficiency",
                "enabled",
                "fixed",
                "full_tank",
                "liters",
                "paid",
                "created_at",
                "date",
                "deleted_at",
                "updated_at",
                "account_id",
                "category_id",
                "credit_card_id",
                "id",
                "parent_transaction_id",
                "recurrence_rule_id",
                "target_invoice_id",
                "user_id",
                "vehicle_id",
                "description",
                "driving_predominance",
                "fuel_type",
                "name",
                "type"
        ));
        columns.put("transaction_item_receipts", Set.of(
                "id", "owner_id", "user_id", "request_id", "item_id", "account_id",
                "movement_id", "request_account_id", "account_name", "amount", "date",
                "kind", "allocations", "created_at", "reversed_at"
        ));
        columns.put("invoicess", Set.of(
                "amount",
                "enabled",
                "month",
                "paid",
                "year",
                "created_at",
                "deleted_at",
                "expiration_date",
                "updated_at",
                "credit_card_id",
                "id",
                "transaction_id",
                "user_id"
        ));
        columns.put("installment_plan", Set.of(
                "amount",
                "original_amount",
                "interest_amount",
                "fine_amount",
                "surcharge_amount",
                "discount_amount",
                "invoice_limit_restored",
                "current_installment",
                "enabled",
                "fixed",
                "paid",
                "total_installments_plan",
                "created_at",
                "date",
                "deleted_at",
                "updated_at",
                "id",
                "invoices_id",
                "purchase_id",
                "user_id",
                "advance_operation_id",
                "advanced_from_invoice_id",
                "advance_corrected_at",
                "description",
                "name",
                "type"
        ));
        columns.put("closed_test_testers", Set.of(
                "enabled",
                "created_at",
                "disabled_at",
                "updated_at",
                "id",
                "email",
                "normalized_email",
                "profile",
                "reason"
        ));
        columns.put("internal_notices", Set.of("id", "recipient_id", "type", "title", "body", "created_at"));
        columns.put("internal_notice_reads", Set.of("user_id", "notice_id"));
        columns.put("support_tickets", Set.of(
                "id", "number", "user_id", "type", "title", "description", "screen", "app_version",
                "environment", "platform", "status", "response", "created_at", "responded_at", "attachment_count"
        ));
        columns.put("push_tokens", Set.of("id", "user_id", "token", "platform", "created_at", "last_seen_at"));
        columns.put("push_preferences", Set.of("user_id", "promotions", "support_replies", "last_promotion_on"));
        return Map.copyOf(columns);
    }
}
