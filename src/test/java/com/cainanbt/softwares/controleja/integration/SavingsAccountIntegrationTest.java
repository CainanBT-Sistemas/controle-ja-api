package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.workers.RecurrenceWorkerService;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.path.json.config.JsonPathConfig;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SavingsAccountIntegrationTest extends BaseTest {

    private static final String BLOCKED = "Poupança só movimenta por transferência";

    @Autowired JdbcTemplate jdbc;

    private String token;
    private String email;
    private String userId;
    private String wallet;
    private String food;
    private String income;

    @BeforeEach
    void setup() {
        token = session();
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE email = ?", email);
        wallet = account("Carteira", "WALLET", "1000.00");
        food = post("/categories", Map.of("name", "Comida", "categoryType", "DESPESA")).getString("id");
        income = post("/categories", Map.of("name", "Extra", "categoryType", "RECEITA")).getString("id");
        userId = jdbc.queryForObject("SELECT user_id FROM accounts WHERE id = ?", UUID.class,
                UUID.fromString(wallet)).toString();
    }

    @Test
    void previewLimitsTwoPercentPerMonth() {
        String savings = savings("1000.00");
        assertPreview(savings, "1020.00", "20", 1, "20", false);
        assertPreview(savings, "1020.01", "20.01", 1, "20", true);
        assertPreview(savings, "900.00", "-100", 1, "20", false);

        backdate(savings, LocalDate.now(DateUtils.zoneId).minusMonths(3).minusDays(5));
        assertPreview(savings, "1080.00", "80", 4, "80", false);
        assertPreview(savings, "1081.00", "81", 4, "80", true);

        // o rendimento reinicia a contagem de meses
        savingsBalance(savings, "1010.00", "YIELD").statusCode(200);
        assertPreview(savings, "1010.00", "0", 1, "20.20", false);

        assertPreview(savings("0.00"), "1.00", "1", 1, "0", true);
    }

    @Test
    void newBalanceEndpointsOnlyForOwnSavings() {
        String savings = savings("100.00");
        request().get("/accounts/" + wallet + "/savings-balance/preview?newBalance=1").then().statusCode(400);
        savingsBalance(wallet, "1", "ADJUSTMENT").statusCode(400);

        String mine = token;
        token = session();
        request().get("/accounts/" + savings + "/savings-balance/preview?newBalance=1").then().statusCode(400);
        savingsBalance(savings, "200", "YIELD").statusCode(400);
        token = mine;
        assertBalance(savings, "100");
    }

    @Test
    void zeroDifferenceAndNegativeYieldRecordNothing() {
        String savings = savings("100.00");
        savingsBalance(savings, "100.00", "YIELD").statusCode(200);
        savingsBalance(savings, "100.00", "ADJUSTMENT").statusCode(200);
        savingsBalance(savings, "90.00", "YIELD").statusCode(400);
        request().body(Map.of("newBalance", "90")).post("/accounts/" + savings + "/savings-balance")
                .then().statusCode(400);
        assertEquals(0, count(savings));
        assertBalance(savings, "100");
    }

    @Test
    void yieldAppearsInReportAndAdjustmentDoesNot() {
        String savings = savings("1000.00");
        savingsBalance(savings, "1012.50", "YIELD").statusCode(200);
        savingsBalance(savings, "1500.00", "ADJUSTMENT").statusCode(200);
        savingsBalance(savings, "1400.00", "ADJUSTMENT").statusCode(200);

        assertBalance(savings, "1400");
        Map<String, Object> entry = jdbc.queryForMap("SELECT t.name, t.type, t.paid, c.name AS category "
                + "FROM transactions t JOIN category c ON c.id = t.category_id "
                + "WHERE t.account_id = ? AND t.amount = 12.50", UUID.fromString(savings));
        assertEquals("Rendimento da poupança", entry.get("name"));
        assertEquals("RECEITA", entry.get("type"));
        assertEquals(true, entry.get("paid"));
        assertEquals("Rendimentos", entry.get("category"));

        JsonPath report = json("/dashboard/monthly-overview?month=" + YearMonth.now(DateUtils.zoneId));
        assertMoney("12.50", report.get("income"));
        assertMoney("0", report.get("expense"));
    }

    @Test
    void yieldRecreatesRenamedOrDeletedCategory() {
        String savings = savings("100.00");
        jdbc.update("UPDATE category SET name = 'Outro nome' WHERE user_id = ? AND name = 'Rendimentos'",
                UUID.fromString(userId));
        savingsBalance(savings, "101.00", "YIELD").statusCode(200);
        jdbc.update("UPDATE category SET deleted_at = 1 WHERE user_id = ? AND name = 'Rendimentos'",
                UUID.fromString(userId));
        savingsBalance(savings, "102.00", "YIELD").statusCode(200);
        assertBalance(savings, "102");
    }

    @Test
    void refusesIncomeAndExpenseButKeepsTransfersAndOldAdjust() {
        String savings = savings("100.00");
        blocked(request().body(transaction("DESPESA", savings, food)).post("/transactions"));
        blocked(request().body(transaction("RECEITA", savings, income)).post("/transactions"));
        String adjustCategory = jdbc.queryForObject("SELECT id FROM category WHERE user_id = ? "
                + "AND name = 'Reajuste de Saldo'", UUID.class, UUID.fromString(userId)).toString();
        blocked(request().body(transaction("RECEITA", savings, adjustCategory)).post("/transactions"));
        Map<String, Object> fixed = transaction("DESPESA", savings, food);
        fixed.putAll(Map.of("isFixed", true, "recurrenceFrequency", "MONTHLY"));
        blocked(request().body(fixed).post("/transactions"));
        assertEquals(0, count(savings));

        transfer(wallet, savings, "50.00");
        transfer(savings, wallet, "10.00");
        assertBalance(savings, "140");
        request().body(Map.of("newBalance", "200")).put("/accounts/" + savings + "/adjust").then().statusCode(200);
        assertBalance(savings, "200");
    }

    @Test
    void refusesEditsThatMoveOrTransformIntoSavings() {
        String savings = savings("100.00");
        String expense = post("/transactions", transaction("DESPESA", wallet, food)).getString("id");
        blocked(request().body(transaction("DESPESA", savings, food)).put("/transactions/" + expense));

        String legacy = legacyAccount();
        String old = post("/transactions", transaction("DESPESA", legacy, food)).getString("id");
        toSavings(legacy);
        blocked(request().body(transaction("RECEITA", legacy, income)).put("/transactions/" + old));
        Map<String, Object> becomesFixed = transaction("DESPESA", legacy, food);
        becomesFixed.putAll(Map.of("isFixed", true, "recurrenceFrequency", "MONTHLY"));
        request().body(becomesFixed).put("/transactions/" + old).then().statusCode(400);
        blocked(request().body(transaction("DESPESA", savings, food)).put("/transactions/" + old));

        Map<String, Object> edit = transaction("DESPESA", legacy, food);
        edit.put("amount", "7.00");
        request().body(edit).put("/transactions/" + old).then().statusCode(200);
        assertBalance(legacy, "93");
    }

    @Test
    void refusesMovingInstallmentSeriesIntoSavings() {
        String savings = savings("100.00");
        Map<String, Object> body = transaction("DESPESA", wallet, food);
        body.putAll(Map.of("installments", 3, "amount", "15.00", "paid", false));
        String first = post("/transactions", body).getString("id");
        Map<String, Object> move = transaction("DESPESA", savings, food);
        move.put("paid", false);
        blocked(request().body(move).put("/transactions/" + first + "?operationScope=ONLY_THIS"));
        assertEquals(0, count(savings));
    }

    @Test
    void existingRecurrenceKeepsGeneratingButCannotBeEdited(@Autowired RecurrenceWorkerService worker) {
        String legacy = legacyAccount();
        Map<String, Object> body = transaction("DESPESA", legacy, food);
        body.putAll(Map.of("isFixed", true, "recurrenceFrequency", "MONTHLY", "paid", false));
        String first = post("/transactions", body).getString("id");
        toSavings(legacy);

        Map<String, Object> edit = new HashMap<>(body);
        edit.put("amount", "9.00");
        blocked(request().body(edit).put("/transactions/" + first + "?operationScope=FROM_THIS_FORWARD"));
        request().body(edit).put("/transactions/" + first + "?operationScope=ONLY_THIS").then().statusCode(200);

        int before = count(legacy);
        jdbc.update("DELETE FROM transactions WHERE account_id = ? AND id <> ?", UUID.fromString(legacy),
                UUID.fromString(first));
        worker.processProjections();
        assertEquals(before, count(legacy));
    }

    @Test
    void refusesInvoicePaymentFromSavings() {
        String savings = savings("500.00");
        String card = post("/cards", Map.of("name", "Cartao", "totalLimit", "5000.00", "closeDay", 28,
                "bestDay", 5)).getString("id");
        String cardAccount = jdbc.queryForObject("SELECT account_id FROM credit_cards WHERE id = ?", UUID.class,
                UUID.fromString(card)).toString();
        post("/transactions", transaction("DESPESA", cardAccount, food));
        UUID invoice = jdbc.queryForObject("SELECT invoices_id FROM installment_plan WHERE user_id = ?", UUID.class,
                UUID.fromString(userId));

        blocked(request().body(Map.of("accountId", savings, "amount", "5.00"))
                .post("/invoices/" + invoice + "/payments"));
        Map<String, Object> payment = transaction("PAGAMENTO_FATURA", savings, food);
        payment.put("targetAccountId", cardAccount);
        blocked(request().body(payment).post("/transactions"));
        assertBalance(savings, "500");
    }

    @Test
    void refusesItemReceiptIntoSavings() {
        String savings = savings("100.00");
        Map<String, Object> body = transaction("RECEITA", wallet, income);
        body.putAll(Map.of("paid", false, "trackItemReceipts", true));
        String owner = post("/transactions", body).getString("id");

        blocked(request().body(Map.of("requestId", UUID.randomUUID(), "accountId", savings, "amount", "5.00",
                "date", DateUtils.getEpochNow())).post("/transactions/" + owner + "/item-receipts"));
        blocked(request().body(Map.of("requestId", UUID.randomUUID(), "accountId", savings,
                "date", DateUtils.getEpochNow())).post("/transactions/" + owner + "/item-receipts/complete"));
        assertBalance(savings, "100");
    }

    @Test
    void refusesSalaryIntoSavings() {
        String savings = savings("100.00");
        request().body(salary(savings)).put("/salary").then().statusCode(400)
                .body(containsString("Troque a conta"));

        String legacy = legacyAccount();
        request().body(salary(legacy)).put("/salary").then().statusCode(200);
        toSavings(legacy);
        // nada novo para lançar: abrir o app continua funcionando
        request().post("/salary/sync").then().statusCode(200);
        jdbc.update("DELETE FROM salary_entries WHERE user_id = ?", UUID.fromString(userId));
        request().post("/salary/sync").then().statusCode(400).body(containsString("Troque a conta"));
    }

    @Test
    void refusesVehicleExpenseInSavings() {
        String savings = savings("100.00");
        String vehicle = post("/vehicles", Map.of("name", "Carro", "brand", "Marca", "model", "Modelo",
                "year", 2026, "currentOdometer", 1000)).getString("id");
        Map<String, Object> body = transaction("DESPESA", savings, food);
        body.remove("categoryId");
        body.put("vehicleId", vehicle);
        blocked(request().body(body).post("/transactions"));

        // veículo não passa pela validação de condição: a recorrência nova precisa ser barrada pela trava
        String legacy = legacyAccount();
        body.put("accountId", legacy);
        String old = post("/transactions", body).getString("id");
        toSavings(legacy);
        body.putAll(Map.of("isFixed", true, "recurrenceFrequency", "MONTHLY"));
        blocked(request().body(body).put("/transactions/" + old));
    }

    private Map<String, Object> salary(String accountId) {
        LocalDate today = LocalDate.now(DateUtils.zoneId);
        return Map.of("fixedSalary", true, "grossSalary", "3000.00", "launchAccountId", accountId,
                "payment", Map.of("count", 1, "first", Map.of("type", "FIXED", "day", today.getDayOfMonth())));
    }

    private void assertPreview(String account, String newBalance, String difference, int months, String limit,
                               boolean suspicious) {
        JsonPath preview = json("/accounts/" + account + "/savings-balance/preview?newBalance=" + newBalance);
        assertMoney(difference, preview.get("difference"));
        assertEquals(months, preview.getInt("months"));
        assertMoney(limit, preview.get("limit"));
        assertEquals(suspicious, preview.getBoolean("suspicious"));
    }

    private void backdate(String account, LocalDate date) {
        jdbc.update("UPDATE accounts SET created_at = ? WHERE id = ?", DateUtils.localDateToEpoch(date),
                UUID.fromString(account));
    }

    private ValidatableResponse savingsBalance(String account, String newBalance, String kind) {
        return request().body(Map.of("newBalance", newBalance, "kind", kind))
                .post("/accounts/" + account + "/savings-balance").then();
    }

    private void blocked(io.restassured.response.Response response) {
        response.then().statusCode(400).body(containsString(BLOCKED));
    }

    private Map<String, Object> transaction(String type, String account, String category) {
        return new HashMap<>(Map.of("name", "Lancamento", "type", type, "amount", "5.00",
                "date", DateUtils.getEpochNow(), "accountId", account, "categoryId", category, "paid", true,
                "isFixed", false));
    }

    private void transfer(String from, String to, String amount) {
        post("/transactions", Map.of("name", "Guardar", "type", "TRANSFERENCIA", "amount", amount,
                "date", DateUtils.getEpochNow(), "accountId", from, "targetAccountId", to, "paid", true,
                "isFixed", false));
    }

    private String account(String name, String type, String balance) {
        return post("/accounts", Map.of("name", name, "type", type, "initialBalance", balance)).getString("id");
    }

    private String savings(String balance) {
        return account("Poupanca " + UUID.randomUUID().toString().substring(0, 6), "SAVINGS", balance);
    }

    /** Conta comum que depois vira poupança, para simular lançamentos anteriores à trava. */
    private String legacyAccount() {
        return account("Antiga " + UUID.randomUUID().toString().substring(0, 6), "BANK", "100.00");
    }

    private void toSavings(String account) {
        jdbc.update("UPDATE accounts SET type = 'SAVINGS' WHERE id = ?", UUID.fromString(account));
    }

    private int count(String account) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM transactions WHERE account_id = ? AND deleted_at IS NULL",
                Integer.class, UUID.fromString(account));
    }

    private void assertBalance(String account, String expected) {
        assertMoney(expected, jdbc.queryForObject("SELECT current_balance FROM accounts WHERE id = ?",
                BigDecimal.class, UUID.fromString(account)));
    }

    private static void assertMoney(String expected, Object actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(new BigDecimal(String.valueOf(actual))),
                "esperado " + expected + ", veio " + actual);
    }

    private JsonPath post(String path, Object body) {
        return request().body(body).post(path).then().statusCode(200).extract().jsonPath();
    }

    private JsonPath json(String path) {
        return request().get(path).then().statusCode(200).extract().jsonPath(JsonPathConfig.jsonPathConfig()
                .numberReturnType(JsonPathConfig.NumberReturnType.BIG_DECIMAL));
    }

    private RequestSpecification request() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    private String session() {
        email = "savings_" + UUID.randomUUID().toString().substring(0, 8) + "@test.local";
        given().contentType(ContentType.JSON)
                .body(Map.of("username", "Savings User", "email", email, "password", "123456"))
                .post("/users/register").then().statusCode(200);
        verifyEmail(email);
        return given().contentType(ContentType.JSON).body(Map.of("email", email, "password", "123456"))
                .post("/auth").then().extract().path("tokens.accessToken");
    }
}
