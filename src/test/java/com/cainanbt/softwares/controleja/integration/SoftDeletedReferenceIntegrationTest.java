package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.AccountDTO;
import com.cainanbt.softwares.controleja.dtos.CategoryDTO;
import com.cainanbt.softwares.controleja.dtos.CreditCardDTO;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.TransactionDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.dtos.VehicleDTO;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.enums.FuelType;
import com.cainanbt.softwares.controleja.enums.RecurrenceFrequency;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.workers.RecurrenceWorkerService;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SoftDeletedReferenceIntegrationTest extends BaseTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RecurrenceWorkerService recurrenceWorker;

    private String token;
    private String accountId;
    private String parentCategoryId;
    private String categoryId;
    private String vehicleId;
    private String cardId;
    private String cardAccountId;
    private String expenseId;
    private String recurringId;
    private String cardPurchaseId;
    private final LocalDate today = LocalDate.now(DateUtils.zoneId);

    @BeforeEach
    void setup() {
        String email = "softdel_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        InsertUpdateUserDTO user = new InsertUpdateUserDTO();
        user.setUsername("Soft Delete");
        user.setEmail(email);
        user.setPassword("123456");
        given().contentType(ContentType.JSON).body(user).post("/users/register").then().statusCode(200);
        verifyEmail(email);
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE email = ?", email);
        token = given().contentType(ContentType.JSON)
                .body(UserLoginDTO.builder().email(email).password("123456").build())
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");

        AccountDTO account = new AccountDTO();
        account.setName("Conta referenciada");
        account.setType(AccountType.WALLET);
        account.setInitialBalance(new BigDecimal("5000.00"));
        accountId = post("/accounts", account).getString("id");

        parentCategoryId = createCategory("Pai referenciado", null);
        categoryId = createCategory("Filha referenciada", parentCategoryId);

        VehicleDTO vehicle = new VehicleDTO();
        vehicle.setName("Veiculo referenciado");
        vehicle.setBrand("Marca");
        vehicle.setModel("Modelo");
        vehicle.setYear(2024);
        vehicle.setCurrentOdometer(new BigDecimal("1000.0"));
        vehicleId = post("/vehicles", vehicle).getString("id");

        CreditCardDTO card = new CreditCardDTO();
        card.setName("Cartao referenciado");
        card.setTotalLimit(new BigDecimal("5000.00"));
        card.setCloseDay(28);
        card.setBestDay(5);
        JsonPath createdCard = post("/cards", card);
        cardId = createdCard.getString("id");
        cardAccountId = createdCard.getString("accountId");

        TransactionDTO expense = expense("Abastecimento referenciado", accountId);
        expense.setPaid(true);
        expense.setVehicleId(UUID.fromString(vehicleId));
        expense.setCurrentOdometer(new BigDecimal("1100.0"));
        expense.setLiters(10.0);
        expense.setFuelType(FuelType.GASOLINA);
        expense.setFullTank(true);
        expenseId = post("/transactions", expense).getString("id");

        TransactionDTO recurring = expense("Recorrente referenciada", accountId);
        recurring.setIsFixed(true);
        recurring.setRecurrenceFrequency(RecurrenceFrequency.MONTHLY);
        recurringId = post("/transactions", recurring).getString("id");

        TransactionDTO purchase = expense("Compra referenciada", cardAccountId);
        purchase.setCreditCardId(UUID.fromString(cardId));
        purchase.setVehicleId(UUID.fromString(vehicleId));
        purchase.setInstallments(2);
        cardPurchaseId = post("/transactions", purchase).getString("id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"account", "category", "parentCategory", "rule", "vehicle", "card", "cardAccount",
            "cardAndAccount", "invoice"})
    @DisplayName("GETs seguem respondendo com os lancamentos quando a referencia tem deleted_at")
    void shouldKeepServingRecordsThatReferenceSoftDeletedData(String kind) {
        switch (kind) {
            case "account" -> softDelete("accounts", accountId);
            case "category" -> softDelete("category", categoryId);
            case "parentCategory" -> softDelete("category", parentCategoryId);
            case "rule" -> jdbc.update("UPDATE recurrence_rules SET deleted_at = 1 WHERE id = "
                    + "(SELECT recurrence_rule_id FROM transactions WHERE id = ?::uuid)", recurringId);
            case "vehicle" -> softDelete("vehicles", vehicleId);
            case "card" -> softDelete("credit_cards", cardId);
            case "cardAccount" -> softDelete("accounts", cardAccountId);
            case "cardAndAccount" -> {
                softDelete("credit_cards", cardId);
                softDelete("accounts", cardAccountId);
            }
            default -> jdbc.update("UPDATE invoicess SET deleted_at = 1 WHERE credit_card_id = ?::uuid", cardId);
        }

        assertReads(!kind.equals("invoice"));
    }

    @Test
    @DisplayName("Excluir veiculo com lancamentos pela API nao quebra as consultas")
    void shouldServeTransactionsAfterVehicleDeletedByApi() {
        auth().delete("/vehicles/" + vehicleId).then().statusCode(200);

        assertReads(true);
    }

    @Test
    @DisplayName("Regra ativa cuja categoria foi excluida pela API nao gera novos lancamentos")
    void shouldNotProjectRuleWithSoftDeletedReference() {
        String emptyCategory = createCategory("Sem lancamentos", null);
        jdbc.update("UPDATE recurrence_rules SET category_id = ?::uuid WHERE id = "
                + "(SELECT recurrence_rule_id FROM transactions WHERE id = ?::uuid)", emptyCategory, recurringId);
        jdbc.update("UPDATE transactions SET date = date - 34560000000 WHERE recurrence_rule_id = "
                + "(SELECT recurrence_rule_id FROM transactions WHERE id = ?::uuid)", recurringId);
        auth().delete("/categories/" + emptyCategory).then().statusCode(200);
        long before = ruleTransactionCount();

        recurrenceWorker.processProjections();

        assertEquals(before, ruleTransactionCount());
    }

    @Test
    @DisplayName("Lancamento pai excluido (filho e fatura ainda apontam) nao quebra as consultas")
    void shouldServeWhenReferencedTransactionIsSoftDeleted() {
        AccountDTO target = new AccountDTO();
        target.setName("Destino");
        target.setType(AccountType.BANK);
        target.setInitialBalance(BigDecimal.ZERO);
        TransactionDTO transfer = expense("Transferencia", accountId);
        transfer.setType(TransactionType.TRANSFERENCIA);
        transfer.setTargetAccountId(UUID.fromString(post("/accounts", target).getString("id")));
        transfer.setCategoryId(null);
        transfer.setPaid(true);
        String transferId = post("/transactions", transfer).getString("id");
        softDelete("transactions", transferId);
        jdbc.update("UPDATE invoicess SET transaction_id = ?::uuid WHERE credit_card_id = ?::uuid",
                expenseId, cardId);
        softDelete("transactions", expenseId);

        auth().queryParam("start", start()).queryParam("end", end()).get("/transactions")
                .then().statusCode(200);
        auth().get("/invoices/" + invoiceId()).then().statusCode(200);
    }

    private void assertReads(boolean invoiceListed) {
        List<Map<String, Object>> list = auth().queryParam("start", start()).queryParam("end", end())
                .get("/transactions").then().statusCode(200).extract().jsonPath().getList("$");
        Map<String, Object> expense = byId(list, expenseId);
        assertEquals(accountId, expense.get("accountId"));
        assertEquals("Conta referenciada", expense.get("accountName"));
        assertEquals(categoryId, expense.get("categoryId"));
        assertEquals("Filha referenciada", expense.get("categoryName"));
        byId(list, recurringId);
        if (invoiceListed) {
            assertTrue(list.stream().anyMatch(item -> String.valueOf(item.get("name")).startsWith("Fatura ")));
        }

        for (String id : List.of(expenseId, recurringId, cardPurchaseId)) {
            auth().get("/transactions/" + id).then().statusCode(200);
        }
        assertEquals(vehicleId, auth().get("/transactions/" + expenseId).jsonPath().getString("vehicleId"));

        List<String> pageIds = auth().queryParam("start", start()).queryParam("end", end())
                .get("/transactions/page").then().statusCode(200).extract().jsonPath().getList("items.id");
        assertTrue(pageIds.contains(expenseId));

        for (String path : List.of("/transactions/vehicle/details", "/dashboard/transaction-details",
                "/dashboard/full-summary", "/dashboard/summary", "/dashboard/expenses-category",
                "/dashboard/credit-expenses-category", "/dashboard/fuel-comparison", "/dashboard/evolution")) {
            auth().queryParam("start", start()).queryParam("end", end()).get(path).then().statusCode(200);
        }
        for (String path : List.of("/accounts", "/categories", "/cards", "/vehicles")) {
            auth().get(path).then().statusCode(200);
        }
        String invoice = invoiceId();
        // Fatura excluida continua respondendo 404, como ja era a regra.
        auth().get("/invoices/" + invoice).then().statusCode(invoiceListed ? 200 : 404);
        Map<String, Object> cycle = jdbc.queryForMap("SELECT month, year FROM invoicess WHERE id = ?::uuid", invoice);
        String cyclePath = "/invoices/card/" + cardId + "/month/" + cycle.get("month") + "/year/" + cycle.get("year");
        auth().get(cyclePath).then().statusCode(200);
        // Pedir adiantamento de um cartao excluido continua sendo "Cartao nao encontrado" (400).
        boolean cardDeleted = jdbc.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM credit_cards WHERE id = ?::uuid", Boolean.class, cardId);
        auth().get(cyclePath + "/advanceable").then().statusCode(cardDeleted ? 400 : 200);
    }

    private long ruleTransactionCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM transactions WHERE recurrence_rule_id = "
                + "(SELECT recurrence_rule_id FROM transactions WHERE id = ?::uuid)", Long.class, recurringId);
    }

    private String invoiceId() {
        return jdbc.queryForObject("SELECT id::text FROM invoicess WHERE credit_card_id = ?::uuid "
                + "ORDER BY expiration_date LIMIT 1", String.class, cardId);
    }

    private void softDelete(String table, String id) {
        assertEquals(1, jdbc.update("UPDATE " + table + " SET deleted_at = 1 WHERE id = ?::uuid", id));
    }

    private Map<String, Object> byId(List<Map<String, Object>> list, String id) {
        return list.stream().filter(item -> id.equals(item.get("id"))).findFirst()
                .orElseThrow(() -> new AssertionError("Lancamento ausente: " + id));
    }

    private long start() {
        return DateUtils.localDateToEpoch(today.minusMonths(2));
    }

    private long end() {
        return DateUtils.localDateToEpoch(today.plusMonths(4));
    }

    private TransactionDTO expense(String name, String account) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("100.00"));
        dto.setDate(DateUtils.localDateToEpoch(today));
        dto.setPaid(false);
        dto.setAccountId(UUID.fromString(account));
        dto.setCategoryId(UUID.fromString(categoryId));
        dto.setIsFixed(false);
        dto.setInstallments(1);
        return dto;
    }

    private String createCategory(String name, String parentId) {
        CategoryDTO dto = new CategoryDTO();
        dto.setName(name);
        dto.setCategoryType("DESPESA");
        if (parentId != null) {
            dto.setParentId(UUID.fromString(parentId));
        }
        return post("/categories", dto).getString("id");
    }

    private JsonPath post(String path, Object body) {
        return auth().contentType(ContentType.JSON).body(body).post(path)
                .then().statusCode(200).extract().jsonPath();
    }

    private RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token);
    }
}
