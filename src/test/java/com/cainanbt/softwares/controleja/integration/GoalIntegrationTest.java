package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.services.push.PushKind;
import com.cainanbt.softwares.controleja.services.push.PushSender;
import com.cainanbt.softwares.controleja.services.retention.PendingAccountPurgeService;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.workers.GoalAlertWorker;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.path.json.config.JsonPathConfig;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

@Import(GoalIntegrationTest.FakeSenderConfig.class)
class GoalIntegrationTest extends BaseTest {

    static class FakeSender implements PushSender {
        final List<String> sent = new CopyOnWriteArrayList<>();

        @Override
        public Result send(String token, PushKind kind) {
            return Result.SENT;
        }

        @Override
        public Result send(String token, PushKind kind, String body) {
            sent.add(token + "|" + kind.value() + "|" + body);
            return Result.SENT;
        }
    }

    @TestConfiguration
    static class FakeSenderConfig {
        @Bean
        @Primary
        FakeSender fakePushSender() {
            return new FakeSender();
        }
    }

    private record Session(String id, String token, String wallet, String food) {
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired FakeSender sender;
    @Autowired GoalAlertWorker worker;
    @Autowired PendingAccountPurgeService purgeService;
    @Autowired @Qualifier("pushExecutor") Executor pushExecutor;

    private Session me;
    private final LocalDate today = LocalDate.now(DateUtils.zoneId);
    private final YearMonth month = YearMonth.from(today);

    @BeforeEach
    void setup() {
        jdbc.update("DELETE FROM goals");
        jdbc.update("DELETE FROM push_tokens");
        sender.sent.clear();
        me = session();
    }

    @Test
    void limitAddsSubcategoryAndCardInstallmentsByPurchaseMonthAndRefundAndAdvanceKeepIt() {
        String lunch = post(me, "/categories", Map.of("name", "Almoco", "categoryType", "DESPESA",
                "parentId", me.food())).getString("id");
        String card = post(me, "/cards", Map.of("name", "Cartao", "totalLimit", "5000.00", "closeDay", 28,
                "bestDay", 5)).getString("id");
        String cardAccount = jdbc.queryForObject("SELECT account_id FROM credit_cards WHERE id = ?", UUID.class,
                UUID.fromString(card)).toString();
        expense(cardAccount, me.food(), "300.00", false, Map.of("installments", 3));
        expense(me.wallet(), lunch, "20.00", true, Map.of());
        expense(me.wallet(), me.food(), "999.00", false, Map.of());
        post(me, "/goals", Map.of("type", "SPENDING_LIMIT", "categoryId", me.food(), "targetAmount", "200.00"));

        assertCurrent("120", month);
        assertCurrent("100", month.plusMonths(1));
        assertCurrent("100", month.plusMonths(2));
        assertCurrent("0", month.plusMonths(3));

        Map<String, Object> second = jdbc.queryForMap("SELECT id, invoices_id, purchase_id AS purchase "
                + "FROM installment_plan WHERE user_id = ? AND current_installment = 2", UUID.fromString(me.id()));
        request(me).body(Map.of("installmentId", second.get("id"), "refundAmount", "30.00"))
                .post("/invoices/" + second.get("invoices_id") + "/refund").then().statusCode(200);
        assertCurrent("120", month);
        assertCurrent("70", month.plusMonths(1));

        Object first = jdbc.queryForObject("SELECT invoices_id FROM installment_plan WHERE user_id = ? "
                + "AND current_installment = 1 AND amount > 0", UUID.class, UUID.fromString(me.id()));
        request(me).body(Map.of("purchaseId", second.get("purchase"), "quantityToAdvance", 2,
                "discountAmount", "10.00")).post("/invoices/" + first + "/advance").then().statusCode(200);
        assertCurrent("120", month);
        assertCurrent("60", month.plusMonths(1));
        assertCurrent("100", month.plusMonths(2));
    }

    @Test
    void refusesForeignResourcesInvalidCombinationsAndDuplicates() {
        Session other = session();
        String savings = savings(me, "50.00");
        given().get("/goals").then().statusCode(401);
        limit(other, me.food(), "100").then().statusCode(400);
        request(other).body(Map.of("type", "SAVINGS", "accountId", savings, "targetAmount", "10"))
                .post("/goals").then().statusCode(400);
        limit(me, me.food(), "0").then().statusCode(400);
        request(me).body(Map.of("type", "SAVINGS", "accountId", me.wallet(), "targetAmount", "10"))
                .post("/goals").then().statusCode(400);
        String goal = limit(me, me.food(), "100").then().statusCode(200).extract().path("id");
        limit(me, me.food(), "200").then().statusCode(400);
        assertEquals(0, json(other, "/goals").getList("$").size());
        request(other).body(Map.of("type", "SPENDING_LIMIT", "categoryId", other.food(), "targetAmount", "1"))
                .put("/goals/" + goal).then().statusCode(404);
        request(other).delete("/goals/" + goal).then().statusCode(404);
        request(me).body(Map.of("type", "SPENDING_LIMIT", "categoryId", me.food(), "targetAmount", "150"))
                .put("/goals/" + goal).then().statusCode(200);
        request(me).delete("/goals/" + goal).then().statusCode(204);
    }

    @Test
    void savingsGoalsSettingsAndRemovalWithTheAccountOrCategory() {
        String savings = savings(me, "300.00");
        post(me, "/goals", Map.of("type", "SAVINGS", "accountId", savings, "targetAmount", "600.00",
                "targetDate", month.plusMonths(3).atDay(1).toString(), "emergencyReserve", true));
        JsonPath goal = json(me, "/goals");
        assertMoney("300", goal.get("[0].currentAmount"));
        assertMoney("100", goal.get("[0].monthlyNeeded"));
        assertMoney("50", goal.get("[0].percent"));
        assertEquals("OK", goal.getString("[0].status"));
        request(me).delete("/accounts/" + me.wallet()).then().statusCode(200);
        String empty = savings(me, "0.00");
        request(me).body(Map.of("type", "SAVINGS", "accountId", empty, "targetAmount", "1",
                "emergencyReserve", true)).post("/goals").then().statusCode(400);
        post(me, "/goals", Map.of("type", "SAVINGS", "accountId", empty, "targetAmount", "1"));

        assertNull(json(me, "/goals/settings").get("suggestions"));
        request(me).body(Map.of("netSalary", "3000.00", "alertsEnabled", true)).put("/goals/settings")
                .then().statusCode(200);
        request(me).body(Map.of("alertsEnabled", false)).put("/goals/settings").then().statusCode(200);
        JsonPath settings = json(me, "/goals/settings");
        assertMoney("1650", settings.get("suggestions.essentialsMax"));
        assertMoney("300", settings.get("suggestions.saveMonthly"));
        assertMoney("18000", settings.get("suggestions.emergencyReserve"));
        assertEquals(false, settings.getBoolean("alertsEnabled"));
        request(me).delete("/goals/settings/salary").then().statusCode(204);
        assertNull(json(me, "/goals/settings").get("netSalary"));

        String category = post(me, "/categories", Map.of("name", "Lazer extra", "categoryType", "DESPESA")).getString("id");
        limit(me, category, "10").then().statusCode(200);
        assertEquals(3, rows("goals", me));
        request(me).delete("/categories/" + category).then().statusCode(200);
        request(me).delete("/accounts/" + empty).then().statusCode(200);
        assertEquals(1, rows("goals", me));
    }

    @Test
    void sendsEachThresholdOnceAndResetAndPurgeRemoveEverything() {
        register(me, "device");
        enableAlerts(true);
        String goal = post(me, "/goals", Map.of("type", "SPENDING_LIMIT", "categoryId", me.food(),
                "targetAmount", "100", "name", "Texto livre")).getString("id");
        expense(me.wallet(), me.food(), "79.99", true, Map.of());
        assertEquals(List.of(), alerts());

        expense(me.wallet(), me.food(), "0.01", true, Map.of());
        String near = "device|goal|Sua meta de " + foodName(goal) + " está quase no limite";
        assertEquals(List.of(near), alerts());
        assertEquals(List.of(near), alerts());

        expense(me.wallet(), me.food(), "20.01", true, Map.of());
        String exceeded = "device|goal|Você estourou o orçamento de " + foodName(goal);
        assertEquals(List.of(near, exceeded), alerts());
        assertEquals(List.of(near, exceeded), alerts());

        request(me).body(Map.of("netSalary", "3000", "alertsEnabled", true)).put("/goals/settings")
                .then().statusCode(200);
        request(me).post("/users/" + me.id() + "/reset").then().statusCode(200);
        assertEquals(0, rows("goals", me));
        JsonPath afterReset = json(me, "/goals/settings");
        assertNull(afterReset.get("netSalary"));
        assertEquals(true, afterReset.getBoolean("alertsEnabled"));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM goal_alerts WHERE goal_id = ?", Integer.class,
                UUID.fromString(goal)));

        Session purged = session();
        limit(purged, purged.food(), "100").then().statusCode(200);
        request(purged).body(Map.of("alertsEnabled", true)).put("/goals/settings").then().statusCode(200);
        jdbc.update("UPDATE users SET deleted_at = 1 WHERE id = ?", UUID.fromString(purged.id()));
        purgeService.purge(2, false, 100, 10);
        assertEquals(0, rows("goals", purged) + rows("goal_settings", purged));
    }

    @Test
    void disabledAlertsSendNothingAndAreNotMarkedAsSent() {
        register(me, "device");
        limit(me, me.food(), "10").then().statusCode(200);
        expense(me.wallet(), me.food(), "50.00", true, Map.of());
        assertEquals(false, json(me, "/goals/settings").getBoolean("alertsEnabled"));
        assertEquals(List.of(), alerts());
        enableAlerts(false);
        assertEquals(List.of(), alerts());

        enableAlerts(true);
        assertEquals(1, alerts().size());
    }

    @Test
    void changingTheTypeOfAGoalAccountOrCategoryRemovesTheGoal() {
        String savings = savings(me, "0.00");
        post(me, "/goals", Map.of("type", "SAVINGS", "accountId", savings, "targetAmount", "10"));
        limit(me, me.food(), "10").then().statusCode(200);

        request(me).body(Map.of("name", "Poupanca renomeada", "type", "SAVINGS", "initialBalance", "0.00"))
                .put("/accounts/" + savings)
                .then().statusCode(200);
        request(me).body(Map.of("name", "Comida boa", "categoryType", "DESPESA")).put("/categories/" + me.food())
                .then().statusCode(200);
        assertEquals(2, rows("goals", me));

        request(me).body(Map.of("name", "Virou conta", "type", "BANK", "initialBalance", "0.00"))
                .put("/accounts/" + savings)
                .then().statusCode(200);
        assertEquals(1, rows("goals", me));
        request(me).body(Map.of("name", "Virou receita", "categoryType", "RECEITA")).put("/categories/" + me.food())
                .then().statusCode(200);
        assertEquals(0, rows("goals", me));
    }

    private void enableAlerts(boolean enabled) {
        request(me).body(Map.of("alertsEnabled", enabled)).put("/goals/settings").then().statusCode(200);
    }

    private List<String> alerts() {
        worker.sendAlerts();
        CompletableFuture.runAsync(() -> { }, pushExecutor).orTimeout(10, TimeUnit.SECONDS).join();
        return List.copyOf(sender.sent);
    }

    private String foodName(String goalId) {
        return jdbc.queryForObject("SELECT c.name FROM goals g JOIN category c ON c.id = g.category_id WHERE g.id = ?",
                String.class, UUID.fromString(goalId));
    }

    private Session session() {
        String email = "goal_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        String id = given().contentType(ContentType.JSON)
                .body(Map.of("username", "Goal User", "email", email, "password", "123456")).post("/users/register")
                .then().statusCode(200).extract().path("id");
        verifyEmail(email);
        String token = given().contentType(ContentType.JSON).body(Map.of("email", email, "password", "123456"))
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");
        Session anonymous = new Session(id, token, null, null);
        String wallet = post(anonymous, "/accounts", Map.of("name", "Carteira", "type", "WALLET",
                "initialBalance", "0.00")).getString("id");
        String food = post(anonymous, "/categories", Map.of("name", "Comida", "categoryType", "DESPESA")).getString("id");
        return new Session(id, token, wallet, food);
    }

    private static RequestSpecification request(Session user) {
        return given().header("Authorization", "Bearer " + user.token()).contentType(ContentType.JSON);
    }

    private static io.restassured.path.json.JsonPath post(Session user, String path, Object body) {
        return request(user).body(body).post(path).then().statusCode(200).extract().jsonPath();
    }

    private io.restassured.response.Response limit(Session user, String category, String target) {
        return request(user).body(Map.of("type", "SPENDING_LIMIT", "categoryId", category, "targetAmount", target))
                .post("/goals");
    }

    private String savings(Session user, String balance) {
        return post(user, "/accounts", Map.of("name", "Poupanca " + balance, "type", "SAVINGS",
                "initialBalance", balance)).getString("id");
    }

    private void register(Session user, String token) {
        request(user).body(Map.of("token", token, "platform", "android")).post("/push/tokens").then().statusCode(204);
    }

    private void expense(String account, String category, String amount, boolean paid, Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of("name", "Gasto " + amount, "type", "DESPESA",
                "amount", amount, "accountId", account, "categoryId", category, "paid", paid, "isFixed", false,
                "date", DateUtils.localDateToEpoch(today)));
        body.putAll(extra);
        post(me, "/transactions", body);
    }

    private JsonPath json(Session user, String path) {
        return request(user).get(path).then().statusCode(200).extract().jsonPath(JsonPathConfig.jsonPathConfig()
                .numberReturnType(JsonPathConfig.NumberReturnType.BIG_DECIMAL));
    }

    private void assertCurrent(String expected, YearMonth at) {
        assertMoney(expected, json(me, "/goals?month=" + at).get("[0].currentAmount"));
    }

    private int rows(String table, Session user) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class,
                UUID.fromString(user.id()));
    }

    private static void assertMoney(String expected, Object value) {
        BigDecimal actual = new BigDecimal(String.valueOf(value));
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "esperado " + expected + ", veio " + actual);
    }
}
