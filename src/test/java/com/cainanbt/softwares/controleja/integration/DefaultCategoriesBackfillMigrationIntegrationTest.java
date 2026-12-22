package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.entities.Category;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.services.AccountsService;
import com.cainanbt.softwares.controleja.services.CategoryService;
import com.cainanbt.softwares.controleja.services.users.UserDefaultDataInitializer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DefaultCategoriesBackfillMigrationIntegrationTest {

    private JdbcTemplate jdbc;

    @Test
    void existingAccountsEndUpWithTheSameDefaultsAsNewOnes() {
        try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")) {
            postgres.start();
            DriverManagerDataSource dataSource = new DriverManagerDataSource(
                    postgres.getJdbcUrl(),
                    postgres.getUsername(),
                    postgres.getPassword()
            );
            migrate(dataSource, "16");
            jdbc = new JdbcTemplate(dataSource);

            UUID oldUser = insertUser("old@controleja.test");
            insertLegacyDefaults(oldUser);
            UUID fixedBills = idOf(oldUser, "Contas Fixas");
            UUID investments = idOf(oldUser, "Investimentos");

            UUID customUser = insertUser("custom@controleja.test");
            insertLegacyDefaults(customUser);
            UUID customTravel = insert(customUser, null, "viagens", "DESPESA", "flight", "#000000", false);

            UUID emptyUser = insertUser("empty@controleja.test");

            migrate(dataSource, "17");

            List<String> expected = defaultsOfANewAccount();
            assertEquals(expected, defaultsOf(oldUser));
            assertEquals(fixedBills, idOf(oldUser, "Assinaturas e Serviços"));
            assertEquals(investments, idOf(oldUser, "Rendimentos"));

            assertEquals(customTravel, idOf(customUser, "viagens"));
            assertEquals(
                    expected.stream()
                            .filter(row -> !row.startsWith("DESPESA||Viagens|") && !row.startsWith("DESPESA|Viagens|"))
                            .toList(),
                    defaultsOf(customUser));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT count(*) FROM category WHERE user_id = ?", Integer.class, emptyUser));
        }
    }

    /** Linhas "tipo|pai|nome|icone|cor" criadas hoje pelo cadastro. */
    private List<String> defaultsOfANewAccount() {
        CategoryService categoryService = mock(CategoryService.class);
        when(categoryService.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));
        new UserDefaultDataInitializer(categoryService, mock(AccountsService.class)).initialize(new Users());

        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryService, atLeastOnce()).save(captor.capture());

        return captor.getAllValues().stream()
                .map(category -> String.join("|",
                        category.getCategoryType(),
                        category.getSubCategory() == null ? "" : category.getSubCategory().getName(),
                        category.getName(),
                        category.getIcon(),
                        category.getColor()))
                .sorted()
                .toList();
    }

    private List<String> defaultsOf(UUID userId) {
        return jdbc.queryForList("""
                        SELECT concat_ws('|', c.category_type, coalesce(p.name, ''), c.name, c.icon, c.color)
                        FROM category c
                        LEFT JOIN category p ON p.id = c.sub_category_id
                        WHERE c.user_id = ? AND c.is_default = true
                        """, String.class, userId)
                .stream()
                .sorted()
                .toList();
    }

    private void insertLegacyDefaults(UUID user) {
        legacy(user, null, "Alimentação", "DESPESA", "restaurant", "#FFCA28");
        UUID housing = legacy(user, null, "Moradia", "DESPESA", "home", "#FF5252");
        legacy(user, housing, "Água", "DESPESA", "water_drop", "#FF5252");
        legacy(user, housing, "Luz", "DESPESA", "bolt", "#FF5252");
        legacy(user, housing, "Internet", "DESPESA", "electrical_services", "#FF5252");
        legacy(user, null, "Transporte", "DESPESA", "directions_car", "#42A5F5");
        legacy(user, null, "Saúde", "DESPESA", "medical_services", "#66BB6A");
        legacy(user, null, "Lazer", "DESPESA", "sports_esports", "#AB47BC");
        legacy(user, null, "Educação", "DESPESA", "school", "#EC407A");
        legacy(user, null, "Mercado", "DESPESA", "shopping_cart", "#FFA726");
        legacy(user, null, "Contas Fixas", "DESPESA", "receipt_long", "#8D6E63");
        legacy(user, null, "Vestuário", "DESPESA", "checkroom", "#26A69A");
        legacy(user, null, "Pets", "DESPESA", "pets", "#795548");
        UUID vehicle = legacy(user, null, "Veículo", "DESPESA", "directions_car", "#3F51B5");
        legacy(user, vehicle, "Abastecimento", "DESPESA", "local_gas_station", "#3F51B5");
        legacy(user, vehicle, "Manutenção", "DESPESA", "build", "#3F51B5");
        legacy(user, vehicle, "Seguro", "DESPESA", "health_and_safety", "#3F51B5");
        legacy(user, vehicle, "Impostos (IPVA/Lic.)", "DESPESA", "receipt", "#3F51B5");
        legacy(user, vehicle, "Multas", "DESPESA", "gavel", "#3F51B5");
        legacy(user, vehicle, "Estacionamento/Pedágio", "DESPESA", "toll", "#3F51B5");
        legacy(user, vehicle, "Estética", "DESPESA", "local_car_wash", "#3F51B5");
        legacy(user, vehicle, "Peças e acessórios", "DESPESA", "build", "#3F51B5");
        legacy(user, null, "Reajuste de Saldo", "REAJUSTE_SALDO", "sync", "#9E9E9E");
        legacy(user, null, "Transferência", "TRANSFERENCIA", "sync", "#9E9E9E");
        legacy(user, null, "Salário", "RECEITA", "attach_money", "#00E676");
        legacy(user, null, "Investimentos", "RECEITA", "trending_up", "#2979FF");
        legacy(user, null, "Outros", "RECEITA", "category", "#BDBDBD");
    }

    private UUID legacy(UUID user, UUID parent, String name, String type, String icon, String color) {
        return insert(user, parent, name, type, icon, color, true);
    }

    private UUID insert(UUID user, UUID parent, String name, String type, String icon, String color,
                        boolean isDefault) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO category (
                    id, user_id, sub_category_id, name, category_type, icon, color,
                    enabled, is_default, is_sub_category, plan_restricted, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, true, ?, ?, false, 1)
                """, id, user, parent, name, type, icon, color, isDefault, parent != null);
        return id;
    }

    private UUID idOf(UUID user, String name) {
        return jdbc.queryForObject(
                "SELECT id FROM category WHERE user_id = ? AND name = ?", UUID.class, user, name);
    }

    private UUID insertUser(String email) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (
                    id, username, password, email, enabled, account_non_expired, account_non_locked,
                    credentials_non_expired, role, oauth2user, local_password_enabled, email_verified,
                    session_version, refresh_token_expiry, created_at
                ) VALUES (?, 'User', 'password', ?, true, true, true,
                          true, 'USER', false, true, true, 0, 0, 1)
                """, id, email);
        return id;
    }

    private void migrate(DriverManagerDataSource dataSource, String target) {
        Flyway.configure()
                .dataSource(dataSource)
                .target(MigrationVersion.fromVersion(target))
                .load()
                .migrate();
    }
}
