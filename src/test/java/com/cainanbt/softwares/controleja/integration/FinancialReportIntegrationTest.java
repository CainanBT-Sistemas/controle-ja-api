package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import io.restassured.http.ContentType;
import io.restassured.path.json.JsonPath;
import io.restassured.path.json.config.JsonPathConfig;
import io.restassured.response.ValidatableResponse;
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
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FinancialReportIntegrationTest extends BaseTest {

    @Autowired
    private JdbcTemplate jdbc;

    private record Session(String token, String email, String wallet, String food) {
    }

    private Session me;
    private final LocalDate today = LocalDate.now(DateUtils.zoneId);

    @BeforeEach
    void setup() {
        me = session("1000.00");
    }

    private Session session(String balance) {
        String email = "report_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        given().contentType(ContentType.JSON)
                .body(Map.of("username", "Report User", "email", email, "password", "123456")).post("/users/register");
        verifyEmail(email);
        plan(email, "PLUS");
        String token = given().contentType(ContentType.JSON).body(Map.of("email", email, "password", "123456"))
                .post("/auth").then().extract().path("tokens.accessToken");
        String wallet = post(token, "/accounts", Map.of("name", "Carteira", "type", "WALLET", "initialBalance", balance))
                .extract().path("id");
        String food = post(token, "/categories", Map.of("name", "Comida", "categoryType", "DESPESA")).extract().path("id");
        return new Session(token, email, wallet, food);
    }

    private void plan(String email, String plan) {
        jdbc.update("update users set plan = ? where email = ?", plan, email);
    }

    @Test
    void simulationIsOnlyForPlus() {
        plan(me.email(), "FREE");
        get(me, "/dashboard/purchase-simulation?amount=100.00").statusCode(403)
                .body("title", is("Recurso do Plus"));
        get(me, "/dashboard/forecast").statusCode(200);
    }

    private static ValidatableResponse post(String token, String path, Object body) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON).body(body)
                .post(path).then().statusCode(200);
    }

    private ValidatableResponse get(Session user, String path) {
        return given().header("Authorization", "Bearer " + user.token()).get(path).then();
    }

    private JsonPath json(Session user, String path) {
        return get(user, path).statusCode(200).extract().jsonPath(JsonPathConfig.jsonPathConfig()
                .numberReturnType(JsonPathConfig.NumberReturnType.BIG_DECIMAL));
    }

    private void transaction(String accountId, String categoryId, String type, String amount, boolean paid,
                             LocalDate date, Map<String, Object> extra) {
        Map<String, Object> body = new HashMap<>(Map.of("name", type + " " + amount, "type", type, "amount", amount,
                "accountId", accountId, "categoryId", categoryId, "paid", paid, "isFixed", false,
                "date", DateUtils.localDateToEpoch(date)));
        body.putAll(extra);
        post(me.token(), "/transactions", body);
    }

    private UUID card(String limit) {
        return UUID.fromString(post(me.token(), "/cards",
                Map.of("name", "Cartao " + limit, "totalLimit", limit, "closeDay", 28, "bestDay", 5)).extract().path("id"));
    }

    private String cardAccount(UUID card) {
        return jdbc.queryForObject("select account_id from credit_cards where id = ?", UUID.class, card).toString();
    }

    private YearMonth firstInvoiceMonth(UUID card) {
        return YearMonth.from(DateUtils.epochToLocalDate(jdbc.queryForObject(
                "select min(expiration_date) from invoicess where credit_card_id = ?", Long.class, card)));
    }

    private String defaultCategory(String name) {
        return jdbc.queryForObject("select c.id from category c join users u on u.id = c.user_id "
                + "where u.email = ? and c.name = ?", UUID.class, me.email(), name).toString();
    }

    private static BigDecimal sum(List<BigDecimal> values) {
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static void assertMoney(String expected, Object value) {
        BigDecimal actual = new BigDecimal(String.valueOf(value));
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "esperado " + expected + ", veio " + actual);
    }

    @Test
    void overviewCountsOneInstallmentIgnoresPaymentAndReajusteAndSumsCategories() {
        UUID card = card("5000.00");
        transaction(cardAccount(card), me.food(), "DESPESA", "1200.00", false, today, Map.of("installments", 12));
        YearMonth month = firstInvoiceMonth(card);
        transaction(me.wallet(), defaultCategory("Reajuste de Saldo"), "DESPESA", "77.00", true, today, Map.of());
        transaction(me.wallet(), me.food(), "DESPESA", "50.00", true, today, Map.of());

        String path = "/dashboard/monthly-overview?month=" + month;
        JsonPath before = json(me, path);
        String expected = month.equals(YearMonth.from(today)) ? "150.00" : "100.00";
        assertMoney(expected, before.get("expense"));
        assertMoney(expected, sum(before.getList("categories.amount")));
        assertMoney(String.valueOf(before.<Object>get("income")), sum(before.getList("incomeCategories.amount")));
        assertEquals(6, before.getList("history").size());

        String invoice = jdbc.queryForObject("select id from invoicess where credit_card_id = ? order by expiration_date limit 1",
                UUID.class, card).toString();
        post(me.token(), "/invoices/" + invoice + "/payments", Map.of("accountId", me.wallet(), "amount", "40.00"));
        assertMoney(expected, json(me, path).get("expense"));

        post(me.token(), "/invoices/" + invoice + "/payments",
                Map.of("accountId", me.wallet(), "amount", "60.00", "discountAmount", "10.00"));
        JsonPath afterDiscount = json(me, "/dashboard/monthly-overview?month=" + YearMonth.from(today));
        assertMoney(String.valueOf(afterDiscount.<Object>get("expense")),
                sum(afterDiscount.getList("categories.amount")));
        assertMoney(month.equals(YearMonth.from(today)) ? "140.00" : "40.00", afterDiscount.get("expense"));
    }

    @Test
    void forecastUsesOpenInvoiceAndDoesNotDuplicateRecurrenceOrInvoicePayment() {
        LocalDate endOfMonth = YearMonth.from(today).atEndOfMonth();
        transaction(me.wallet(), me.food(), "DESPESA", "100.00", false, today,
                Map.of("isFixed", true, "recurrenceFrequency", "MONTHLY"));
        transaction(me.wallet(), me.food(), "RECEITA", "30.00", false, today.minusDays(3), Map.of());
        String income = defaultCategory("Reajuste de Saldo");
        String savings = post(me.token(), "/accounts", Map.of("name", "Guardado", "type", "SAVINGS",
                "initialBalance", "0.00", "calculateBalance", false)).extract().path("id");
        transaction(me.wallet(), income, "TRANSFERENCIA", "25.00", false, endOfMonth, Map.of("targetAccountId", savings));

        UUID card = card("5000.00");
        transaction(cardAccount(card), me.food(), "DESPESA", "200.00", false, today, Map.of());
        // vencimento da fatura aberta trazido para o mes atual
        jdbc.update("update invoicess set month = ?, year = ?, expiration_date = ? where credit_card_id = ?",
                today.getMonthValue(), today.getYear(), DateUtils.localDateToEpoch(today), card);
        jdbc.update("update credit_cards set best_day = 1, close_day = 1 where id = ?", card);
        transaction(me.wallet(), me.food(), "PAGAMENTO_FATURA", "200.00", false, today,
                Map.of("targetAccountId", cardAccount(card)));

        JsonPath forecast = json(me, "/dashboard/forecast");
        List<String> kinds = forecast.getList("items.kind");
        assertEquals(1, kinds.stream().filter("INVOICE"::equals).count());
        assertEquals(1, kinds.stream().filter("EXPENSE"::equals).count());
        assertEquals(1, kinds.stream().filter("TRANSFER"::equals).count());
        assertEquals(3, kinds.size());
        assertMoney("1000.00", forecast.get("currentBalance"));
        assertMoney("675.00", forecast.get("endBalance"));
        assertMoney("30.00", forecast.get("overdueIncome"));
        assertEquals(today.toString(), forecast.<String>get("items[0].date"));
        LocalDate.parse(forecast.<String>get("lowestDate"));
    }

    @Test
    void simulationWritesNothingAndRespectsLimit() {
        UUID card = card("300.00");
        String counts = "select (select count(*) from transactions) || '/' || (select count(*) from installment_plan) "
                + "|| '/' || (select count(*) from invoicess) || '/' || (select sum(current_limit) from credit_cards)";
        String before = jdbc.queryForObject(counts, String.class);

        get(me, "/dashboard/purchase-simulation?amount=300.01&creditCardId=" + card).statusCode(200)
                .body("result", is("NOT_FITS")).body("reason", is("CARD_LIMIT"));
        get(me, "/dashboard/purchase-simulation?amount=100.00").statusCode(200)
                .body("result", is("FITS")).body("reason", nullValue())
                .body("comfortableMonths", is(1)).body("months[0].month", is(YearMonth.from(today).toString()));
        get(me, "/dashboard/purchase-simulation?amount=100.00&installments=3&creditCardId=" + card).statusCode(200)
                .body("result", is("NO_DATA")).body("reason", is("NO_INCOME"));

        assertEquals(before, jdbc.queryForObject(counts, String.class));
        get(me, "/dashboard/purchase-simulation?amount=0").statusCode(400);
        get(me, "/dashboard/purchase-simulation?amount=10.001").statusCode(400);
        get(me, "/dashboard/purchase-simulation?amount=10&installments=13").statusCode(400);
        get(me, "/dashboard/monthly-overview?month=2026-13").statusCode(400);
    }

    @Test
    void recurringSalaryCoversTwelveInstallmentsAndIncomeCategoriesSkipReajuste() {
        String salary = post(me.token(), "/categories", Map.of("name", "Salario", "categoryType", "RECEITA"))
                .extract().path("id");
        transaction(me.wallet(), salary, "RECEITA", "3000.00", true, today,
                Map.of("isFixed", true, "recurrenceFrequency", "MONTHLY"));
        transaction(me.wallet(), defaultCategory("Reajuste de Saldo"), "RECEITA", "55.00", true, today, Map.of());
        UUID card = card("5000.00");

        get(me, "/dashboard/purchase-simulation?amount=1200.00&installments=12&creditCardId=" + card).statusCode(200)
                .body("result", is("FITS"));
        JsonPath overview = json(me, "/dashboard/monthly-overview?month=" + YearMonth.from(today));
        assertEquals(List.of("Salario"), overview.getList("incomeCategories.name"));
        assertMoney("3000.00", overview.get("incomeCategories[0].amount"));
        assertEquals("0", String.valueOf(overview.<Object>get("incomeCategories[0].previousAmount")));
        assertMoney("3000.00", overview.get("income"));
    }

    @Test
    void usersOnlySeeTheirOwnData() {
        UUID card = card("5000.00");
        transaction(me.wallet(), me.food(), "DESPESA", "90.00", true, today, Map.of());
        transaction(me.wallet(), me.food(), "DESPESA", "10.00", false, today, Map.of());
        transaction(cardAccount(card), me.food(), "DESPESA", "200.00", false, today, Map.of());
        Session other = session("5.00");

        get(other, "/dashboard/monthly-overview?month=" + YearMonth.from(today)).statusCode(200)
                .body("expense", is(0)).body("categories.size()", is(0)).body("health.status", is("NO_DATA"));
        JsonPath forecast = json(other, "/dashboard/forecast");
        assertMoney("5.00", forecast.get("currentBalance"));
        assertEquals(0, forecast.getList("items").size());
        int status = get(other, "/dashboard/purchase-simulation?amount=1&creditCardId=" + card)
                .extract().statusCode();
        assertEquals(4, status / 100);
    }
}
