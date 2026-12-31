package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TripReceivablesTest extends BaseTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.cainanbt.softwares.controleja.services.AccountActionEmailSender emailSender;
    @Autowired JdbcTemplate jdbc;
    private String token;
    private UUID user;
    private String account;
    private String expense;
    private final long date = DateUtils.getEpochNow();
    private final long month = 31L * 24 * 60 * 60 * 1000;

    @BeforeEach
    void setup() {
        String email = "trip-" + UUID.randomUUID() + "@test.com";
        user = UUID.fromString(given().contentType(ContentType.JSON)
                .body(Map.of("username", "Trip tester", "email", email, "password", "123456"))
                .post("/users/register").then().statusCode(200).extract().path("id"));
        verifyEmail(email);
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE id = ?", user);
        token = given().contentType(ContentType.JSON).body(Map.of("email", email, "password", "123456"))
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");
        account = request().body(Map.of("name", "Conta", "type", "BANK", "initialBalance", 1000))
                .post("/accounts").then().statusCode(200).extract().path("id");
        String category = request().body(Map.of("name", "Viagem teste", "categoryType", "DESPESA"))
                .post("/categories").then().statusCode(200).extract().path("id");
        expense = request().body(Map.of("name", "Hotel", "type", "DESPESA", "amount", 100, "date", date,
                        "paid", true, "isFixed", false, "accountId", account, "categoryId", category))
                .post("/transactions").then().statusCode(200).extract().path("id");
    }

    @Test
    void receivesInPartsLocksSharesAndReopensWhenEntryIsDeleted() {
        var created = request().body(trip(null, 2, null)).post("/trips").then().statusCode(201)
                .body("participants[1].outstanding", is(50.0f)).extract().jsonPath();
        String id = created.getString("id");
        String person = created.getString("participants[1].id");
        assertEquals(1, alerts().stream().filter(a -> "DIVISAO".equals(a.get("type"))).count());

        UUID first = UUID.randomUUID();
        request().body(receipt(first, 20)).post(receipts(id, person)).then().statusCode(200)
                .body("participants[1].outstanding", is(30.0f)).body("participants[1].paid", is(false));
        request().body(receipt(first, 20)).post(receipts(id, person)).then().statusCode(200)
                .body("participants[1].received", is(20.0f));
        assertBalance("920.00");
        request().body(receipt(UUID.randomUUID(), 31)).post(receipts(id, person)).then().statusCode(400);

        // Partes travadas depois do primeiro pagamento; nome e data continuam livres.
        request().body(trip(person, 3, null)).put("/trips/" + id).then().statusCode(400);
        request().body(trip(person, 2, date)).put("/trips/" + id).then().statusCode(200)
                .body("participants[1].received", is(20.0f));

        request().body(receipt(UUID.randomUUID(), 30)).post(receipts(id, person)).then().statusCode(200)
                .body("participants[1].paid", is(true)).body("participants[1].outstanding", is(0.0f));
        assertBalance("950.00");
        assertEquals(0, alerts().size());

        // Gasto excluído depois do pagamento não impede salvar nome e data.
        request().delete("/transactions/" + expense).then().statusCode(anyOf(is(200), is(204)));
        var body = new java.util.HashMap<>(trip(person, 2, date));
        body.put("expenseIds", List.of());
        request().body(body).put("/trips/" + id).then().statusCode(200);
        request().delete("/transactions/" + first).then().statusCode(anyOf(is(200), is(204)));
        assertBalance("1030.00");
        request().get("/trips").then().statusCode(200).body("[0].participants[1].received", is(30.0f));
    }

    @Test
    void otherPeopleAndFreePlanCannotReceiveAndHomeStillLoads() {
        var created = request().body(trip(null, 2, date + 3 * month)).post("/trips").then().statusCode(201)
                .extract().jsonPath();
        // Data combinada muito depois do período não aparece ainda.
        assertEquals(0, alerts().size());
        request().body(receipt(UUID.randomUUID(), 10))
                .post(receipts(created.getString("id"), UUID.randomUUID().toString())).then().statusCode(404);
        jdbc.update("UPDATE users SET plan = 'FREE' WHERE id = ?", user);
        assertEquals(0, alerts().size());
        request().body(receipt(UUID.randomUUID(), 10))
                .post(receipts(created.getString("id"), created.getString("participants[1].id")))
                .then().statusCode(403);
    }

    @Test
    void onlyPartOfAnExpenseEntersTheSplitWithItsReason() {
        var body = new java.util.HashMap<>(trip(null, 2, null));
        body.put("adjustments", Map.of(expense, Map.of("amount", 120, "reason", "Rodei na cidade")));
        request().body(body).post("/trips").then().statusCode(400);
        body.put("adjustments", Map.of(expense, Map.of("amount", 80, "reason", "x".repeat(81))));
        request().body(body).post("/trips").then().statusCode(400);

        body.put("adjustments", Map.of(expense, Map.of("amount", 80, "reason", "Rodei na cidade")));
        var created = request().body(body).post("/trips").then().statusCode(201)
                .body("total", is(80.0f)).body("expenses[0].fullAmount", is(100.0f))
                .body("expenses[0].reason", is("Rodei na cidade"))
                .body("participants[1].outstanding", is(40.0f)).extract().jsonPath();
        String id = created.getString("id");
        String person = created.getString("participants[1].id");

        // Motivo é opcional.
        body = new java.util.HashMap<>(trip(person, 2, null));
        body.put("adjustments", Map.of(expense, Map.of("amount", 80, "reason", " ")));
        request().body(body).put("/trips/" + id).then().statusCode(200)
                .body("total", is(80.0f)).body("expenses[0].reason", org.hamcrest.Matchers.nullValue());
        body.put("adjustments", Map.of(expense, Map.of("amount", 80, "reason", "Rodei na cidade")));
        request().body(body).put("/trips/" + id).then().statusCode(200);

        // App antigo não manda o campo: o valor informado continua.
        request().body(trip(person, 2, null)).put("/trips/" + id).then().statusCode(200).body("total", is(80.0f));

        request().body(receipt(UUID.randomUUID(), 10)).post(receipts(id, person)).then().statusCode(200);
        var locked = new java.util.HashMap<>(trip(person, 2, null));
        locked.put("adjustments", Map.of());
        request().body(locked).put("/trips/" + id).then().statusCode(400);
        locked.put("adjustments", Map.of(expense, Map.of("amount", 80.00, "reason", "Trecho urbano")));
        request().body(locked).put("/trips/" + id).then().statusCode(200)
                .body("total", is(80.0f)).body("expenses[0].reason", is("Trecho urbano"));

        // Gasto reduzido abaixo do valor informado (estorno, edição): nome e data continuam editáveis.
        jdbc.update("UPDATE transactions SET amount = 60 WHERE id = ?", UUID.fromString(expense));
        var reduced = new java.util.HashMap<>(trip(person, 2, date));
        reduced.put("name", "Londrina 2026");
        reduced.put("adjustments", Map.of());
        request().body(reduced).put("/trips/" + id).then().statusCode(200).body("total", is(60.0f));
    }

    private Map<String, Object> trip(String person, int shares, Long dueDate) {
        var other = new java.util.HashMap<String, Object>(Map.of("name", "Lucas", "shares", shares, "me", false, "paid", false));
        other.put("id", person);
        other.put("dueDate", dueDate);
        String me = person == null ? null : request().get("/trips").jsonPath().getString("[0].participants[0].id");
        var self = new java.util.HashMap<String, Object>(Map.of("name", "Você", "shares", 2, "me", true, "paid", false));
        self.put("id", me);
        return Map.of("name", "Londrina", "participants", List.of(self, other), "expenseIds", List.of(expense));
    }

    private Map<String, Object> receipt(UUID requestId, int amount) {
        return Map.of("requestId", requestId, "accountId", account, "amount", amount, "date", date);
    }

    private String receipts(String trip, String person) {
        return "/trips/" + trip + "/participants/" + person + "/receipts";
    }

    private List<Map<String, Object>> alerts() {
        var json = request().get("/dashboard/full-summary?start=" + (date - month) + "&end=" + (date + month))
                .then().statusCode(200).extract().jsonPath();
        var all = new java.util.ArrayList<Map<String, Object>>(json.getList("pendingReceivables"));
        all.addAll(json.getList("overdueReceivables"));
        return all;
    }

    private void assertBalance(String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(jdbc.queryForObject(
                "SELECT current_balance FROM accounts WHERE id = ?", BigDecimal.class, UUID.fromString(account))));
    }

    private RequestSpecification request() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }
}
