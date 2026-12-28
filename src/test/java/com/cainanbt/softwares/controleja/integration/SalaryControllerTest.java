package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import io.restassured.http.ContentType;
import io.restassured.response.ValidatableResponse;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SalaryControllerTest extends BaseTest {

    @Autowired
    private JdbcTemplate jdbc;

    private String email;
    private String token;

    @BeforeEach
    void setup() {
        email = "salary_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        given().contentType(ContentType.JSON)
                .body(Map.of("username", "Salary User", "email", email, "password", "123456")).post("/users/register");
        verifyEmail(email);
        token = given().contentType(ContentType.JSON).body(Map.of("email", email, "password", "123456"))
                .post("/auth").then().extract().path("tokens.accessToken");
    }

    private RequestSpecification auth() {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON);
    }

    private ValidatableResponse save(Object body) {
        return auth().body(body).put("/salary").then();
    }

    private static Map<String, Object> fixed(Object gross, List<?> deductions) {
        return Map.of("fixedSalary", true, "grossSalary", gross, "dependents", 0, "deductions", deductions);
    }

    @Test
    void savesAnswerAndFeedsGoalSuggestions() {
        auth().get("/salary").then().statusCode(200).body("answered", is(false));

        save(fixed(5000, List.of(Map.of("name", "Plano de saúde", "amount", 200)))).statusCode(200)
                .body("breakdown.inss", is(501.51f))
                .body("breakdown.irrf", is(0.0f))
                .body("breakdown.net", is(4298.49f))
                .body("breakdown.tableYear", is(2026))
                .body("plus", is(false))
                .body("taxNotice", nullValue());
        auth().get("/goals/settings").then().body("netSalary", is(4298.49f));

        save(Map.of("fixedSalary", false)).statusCode(200)
                .body("answered", is(true)).body("breakdown", nullValue()).body("deductions", hasSize(0));
        auth().get("/goals/settings").then().body("netSalary", nullValue());
    }

    @Test
    void rejectsImpossibleValues() {
        save(Map.of("fixedSalary", true)).statusCode(400);
        save(fixed(-1, List.of())).statusCode(400);
        save(fixed(1000, List.of(Map.of("name", "Tudo", "amount", 5000)))).statusCode(400);
        auth().body(fixed(3000, List.of())).post("/salary/preview").then().statusCode(200);
        auth().get("/salary").then().body("answered", is(false));
    }

    private String account() {
        return auth().body(Map.of("name", "Banco " + UUID.randomUUID().toString().substring(0, 6), "type", "BANK",
                        "initialBalance", 100))
                .post("/accounts").then().statusCode(200).extract().path("id");
    }

    private static Map<String, Object> twice(String accountId) {
        Map<String, Object> body = new HashMap<>(fixed(5000, List.of()));
        body.put("payment", Map.of("count", 2, "advancePercent", 40,
                "first", Map.of("type", "FIXED", "day", 31), "second", Map.of("type", "BUSINESS", "day", 5)));
        if (accountId != null) {
            body.put("launchAccountId", accountId);
        }
        return body;
    }

    private int pending() {
        return jdbc.queryForObject("select count(*) from transactions t join users u on u.id = t.user_id "
                + "where u.email = ? and t.deleted_at is null and t.paid = false", Integer.class, email);
    }

    @Test
    void splitsSalaryAndLaunchesExpectedIncomeOnce() {
        auth().body(twice(null)).post("/salary/preview").then().statusCode(200)
                .body("parts", hasSize(2))
                .body("parts[0].amount", is(2000.0f))
                .body("parts[1].amount", is(2498.49f));

        String account = account();
        save(twice(account)).statusCode(200).body("launchAccountId", is(account));
        int launched = pending();
        assertTrue(launched >= 2 && launched <= 4, "lancamentos: " + launched);

        // Valor alterado pelo usuario sobrevive a abertura do app.
        jdbc.update("update transactions set amount = 1234 where paid = false and user_id = "
                + "(select id from users where email = ?)", email);
        auth().post("/salary/sync").then().statusCode(200);
        assertEquals(launched, pending());
        assertEquals(launched, jdbc.queryForObject("select count(*) from transactions where amount = 1234 and user_id = "
                + "(select id from users where email = ?)", Integer.class, email));

        // Apagado pelo usuario nao volta.
        jdbc.update("update transactions set deleted_at = 1 where id = (select transaction_id from salary_entries "
                + "where user_id = (select id from users where email = ?) limit 1)", email);
        auth().post("/salary/sync").then().statusCode(200);
        assertEquals(launched - 1, pending());

        // Parar de lancar retira os pendentes.
        save(twice(null)).statusCode(200);
        assertEquals(0, pending());
    }

    @Test
    void confirmingPaysTheLaunchedIncomeWithoutDuplicating() {
        String account = account();
        save(twice(account)).statusCode(200);
        int launched = pending();
        Map<String, Object> entry = jdbc.queryForMap("select reference_month, part from salary_entries "
                + "where user_id = (select id from users where email = ?) order by reference_month, part limit 1", email);
        String path = "/salary/receipts/" + entry.get("reference_month") + "/" + entry.get("part");

        auth().body(Map.of("received", 1000)).put(path).then().statusCode(200);
        auth().body(Map.of("received", 1100)).put(path).then().statusCode(200);

        assertEquals(launched - 1, pending());
        auth().get("/accounts/" + account).then().body("currentBalance", is(1200.0f));
        // Corrigir para menos tira a diferenca do saldo.
        auth().body(Map.of("received", 900)).put(path).then().statusCode(200);
        auth().get("/accounts/" + account).then().body("currentBalance", is(1000.0f));
    }

    @Test
    void receivingFromTheStatementAlsoFillsTheHistory() {
        save(twice(account())).statusCode(200);
        Map<String, Object> entry = jdbc.queryForMap("select reference_month, part, transaction_id from salary_entries "
                + "where user_id = (select id from users where email = ?) order by reference_month, part limit 1", email);
        jdbc.update("update transactions set paid = true, amount = 900 where id = ?", entry.get("transaction_id"));

        auth().get("/salary").then().statusCode(200)
                .body("receipts", hasSize(1))
                .body("receipts[0].month", is(entry.get("reference_month")))
                .body("receipts[0].received", is(900.0f))
                .body("occurrences.find { it.received != null }.received", is(900.0f));

        jdbc.update("update transactions set paid = false where id = ?", entry.get("transaction_id"));
        auth().get("/salary").then().body("receipts", hasSize(0));
    }

    @Test
    void launchNeedsPayDaysAndAValidSplit() {
        Map<String, Object> noDay = new HashMap<>(fixed(3000, List.of()));
        noDay.put("launchAccountId", account());
        save(noDay).statusCode(400);
        Map<String, Object> noSplit = new HashMap<>(fixed(3000, List.of()));
        noSplit.put("payment", Map.of("count", 2));
        save(noSplit).statusCode(400);
    }

    @Test
    void historyIsFreeAndTaxNoticeIsOnlyForPlus() {
        save(fixed(6000, List.of())).statusCode(200);
        String month = YearMonth.now().minusMonths(1).toString();
        auth().body(Map.of("received", 4900)).put("/salary/receipts/" + month + "/1").then().statusCode(200)
                .body("receipts", hasSize(1))
                .body("taxNotice", nullValue());

        jdbc.update("update users set plan = 'PLUS' where email = ?", email);
        auth().body(Map.of("received", 4900)).put("/salary/receipts/" + month + "/1").then().statusCode(200)
                .body("receipts", hasSize(1))
                .body("receipts[0].received", is(4900))
                .body("taxNotice.mayNeedToDeclare", is(true))
                .body("taxNotice.limitYear", is(2025));
        auth().body(Map.of("received", 4950)).put("/salary/receipts/" + month + "/1").then().body("receipts", hasSize(1));
        auth().body(Map.of("received", 1)).put("/salary/receipts/2999-01/1").then().statusCode(400);

        auth().delete("/goals/settings/salary").then().statusCode(204);
        auth().get("/salary").then().body("answered", is(false)).body("receipts", hasSize(0));
    }
}
