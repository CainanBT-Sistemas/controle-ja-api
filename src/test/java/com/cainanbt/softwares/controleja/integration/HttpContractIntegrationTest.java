package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Compara o JSON cru (ordem, nulos, numeros, status) com o gravado antes da troca do Spring Boot.
 */
class HttpContractIntegrationTest extends BaseTest {

    private final StringBuilder actual = new StringBuilder();

    @Test
    void keepsRawHttpContract() throws IOException {
        String email = "contract-" + UUID.randomUUID() + "@test.com";
        record("register", json().body("""
                {"username":"Contrato","email":"%s","password":"Test-123456","unknown":1}
                """.formatted(email)).post("/users/register"));
        verifyEmail(email);
        Response login = json().body("""
                {"email":"%s","password":"Test-123456"}
                """.formatted(email)).post("/auth");
        record("login", login);
        String token = login.path("tokens.accessToken");

        Response account = auth(token).body("""
                {"name":"Banco","type":"BANK","initialBalance":1000.50}
                """).post("/accounts");
        record("account", account);
        String accountId = account.path("id");
        Response category = auth(token).body("""
                {"name":"Contrato","categoryType":"DESPESA"}
                """).post("/categories");
        record("category", category);

        Response transaction = auth(token).body("""
                {"name":"Compra","type":"DESPESA","amount":30.10,"date":1750000000000,"paid":true,"isFixed":false,
                 "accountId":"%s","categoryId":"%s","items":[{"name":"A","amount":10},{"name":"B","amount":20.10}]}
                """.formatted(accountId, category.<String>path("id"))).post("/transactions");
        record("transaction", transaction);
        record("transactionPage", auth(token).get("/transactions/page?start=1740000000000&end=1760000000000"));
        record("accounts", auth(token).get("/accounts"));

        record("stringOdometer", auth(token).body("""
                {"name":"Carro","brand":"X","model":"Y","year":2020,"currentOdometer":"100"}
                """).post("/vehicles"));
        record("vehicle", auth(token).body("""
                {"name":"Carro","brand":"X","model":"Y","year":2020,"currentOdometer":100}
                """).post("/vehicles"));
        record("validation", auth(token).body("""
                {"name":"Banco","type":"BANK"}
                """).post("/accounts"));
        record("badEnum", auth(token).body("""
                {"name":"Banco","type":"NOPE","initialBalance":1}
                """).post("/accounts"));
        record("badJson", auth(token).body("{").post("/accounts"));
        record("badUuid", auth(token).get("/accounts/nope"));
        record("missingAccount", auth(token).get("/accounts/" + UUID.randomUUID()));
        record("unknownRoute", auth(token).get("/nope"));
        record("wrongMethod", auth(token).delete("/accounts"));
        record("unsupportedMediaType", auth(token).contentType(ContentType.TEXT).body("x").post("/accounts"));
        record("deleteCategory", auth(token).delete("/categories/" + category.<String>path("id")));
        record("deleteAccount", auth(token).delete("/accounts/" + accountId));
        record("afterDeleteAccount", auth(token).get("/accounts/" + accountId));
        record("afterDeleteAccounts", auth(token).get("/accounts"));
        record("afterDeleteCategories", auth(token).get("/categories"));
        record("afterDeleteTransaction", auth(token).get("/transactions/" + transaction.<String>path("id")));
        record("afterDeletePage", auth(token).get("/transactions/page?start=1740000000000&end=1760000000000"));
        record("deleteTransaction", auth(token).delete("/transactions/" + transaction.<String>path("id")));
        record("goneTransaction", auth(token).get("/transactions/" + transaction.<String>path("id")));
        record("goneCategory", auth(token).delete("/categories/" + category.<String>path("id")));
        record("adjust", auth(token).body("""
                {"newBalance":0}
                """).put("/accounts/" + accountId + "/adjust"));
        record("goneAccount", auth(token).delete("/accounts/" + accountId));
        record("goneAccountGet", auth(token).get("/accounts/" + accountId));
        record("goneAccounts", auth(token).get("/accounts"));
        record("gonePage", auth(token).get("/transactions/page?start=1740000000000&end=1900000000000"));
        record("anonymous", given().get("/accounts"));
        record("health", given().basePath("").get("/actuator/health"));
        record("liveness", given().basePath("").get("/actuator/health/liveness"));

        Files.writeString(Path.of("target", "http-contract.txt"), actual.toString(), StandardCharsets.UTF_8);
        try (var expected = getClass().getResourceAsStream("/contract/http-contract.txt")) {
            assertEquals(new String(expected.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n"),
                    actual.toString());
        }
    }

    private void record(String name, Response response) {
        String body = response.asString()
                .replaceAll("eyJ[\\w-]+\\.[\\w-]+\\.[\\w-]+", "<jwt>")
                .replaceAll("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", "<uuid>")
                .replaceAll("contract-<uuid>", "contract")
                .replaceAll("\\b1[6-9]\\d{11}\\b", "<millis>")
                .replaceAll("\"correlationId\":\"[^\"]*\"", "\"correlationId\":\"<id>\"")
                .replaceAll("\"refreshToken\":\"[^\"]*\"", "\"refreshToken\":\"<token>\"");
        actual.append(name).append(' ').append(response.statusCode()).append(' ').append(body).append('\n');
    }

    private RequestSpecification json() {
        return given().contentType(ContentType.JSON);
    }

    private RequestSpecification auth(String token) {
        return json().header("Authorization", "Bearer " + token);
    }
}
