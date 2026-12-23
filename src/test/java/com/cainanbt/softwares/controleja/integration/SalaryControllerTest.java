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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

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

    @Test
    void historyAndTaxNoticeAreOnlyForPlus() {
        save(fixed(6000, List.of())).statusCode(200);
        String month = YearMonth.now().minusMonths(1).toString();
        auth().body(Map.of("received", 4900)).put("/salary/receipts/" + month).then().statusCode(403);

        jdbc.update("update users set plan = 'PLUS' where email = ?", email);
        auth().body(Map.of("received", 4900)).put("/salary/receipts/" + month).then().statusCode(200)
                .body("receipts", hasSize(1))
                .body("receipts[0].received", is(4900))
                .body("taxNotice.mayNeedToDeclare", is(true))
                .body("taxNotice.limitYear", is(2025));
        auth().body(Map.of("received", 4950)).put("/salary/receipts/" + month).then().body("receipts", hasSize(1));
        auth().body(Map.of("received", 1)).put("/salary/receipts/2999-01").then().statusCode(400);

        auth().delete("/goals/settings/salary").then().statusCode(204);
        auth().get("/salary").then().body("answered", is(false)).body("receipts", hasSize(0));
    }
}
