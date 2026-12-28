package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.services.AccountActionEmailSender;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Map;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.is;

class InternalNoticeControllerTest extends BaseTest {
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AccountActionEmailSender emailSender;

    @Test
    void keepsAcknowledgmentsIndependentAndRestrictsPublicationAndPrivateNotices() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V15__internal_notices.sql"))
                .execute(jdbc.getDataSource());
        var reader = account(false);
        var other = account(false);
        var operator = account(true);
        var globalBody = Map.of("title", "Novidades", "body", "Veja a atualização", "type", "RELEASE");
        given().get("/notices").then().statusCode(401);
        request(reader).body(globalBody).post("/notices").then().statusCode(403);
        String global = request(operator).body(globalBody).post("/notices")
                .then().statusCode(201).extract().path("id");
        String directed = request(operator).body(Map.of("title", "Conta", "body", "Mensagem",
                        "type", "ACCOUNT", "recipientId", reader.id()))
                .post("/notices").then().statusCode(201).extract().path("id");

        request(reader).get("/notices").then().statusCode(200).body("id", hasItems(global, directed));
        request(reader).get("/notices/unread-count").then().statusCode(200).body("count", is(2));
        request(other).get("/notices/unread-count").then().statusCode(200).body("count", is(1));
        request(other).put("/notices/" + directed + "/read").then().statusCode(404);
        request(reader).put("/notices/" + global + "/read").then().statusCode(204);
        request(reader).put("/notices/" + global + "/read").then().statusCode(204);
        request(reader).get("/notices/unread-count").then().statusCode(200).body("count", is(1));
        request(reader).get("/notices").then().statusCode(200)
                .body("find { it.id == '" + global + "' }.read", is(true));
        request(other).get("/notices/unread-count").then().statusCode(200).body("count", is(1));
    }

    private record Account(String id, String token) {}

    private Account account(boolean administrator) {
        String email = "notice-" + UUID.randomUUID() + "@test.com";
        var registration = new InsertUpdateUserDTO();
        registration.setUsername("Teste de avisos");
        registration.setEmail(email);
        registration.setPassword("Test-123456");
        String id = given().contentType(ContentType.JSON).body(registration).post("/users/register")
                .then().statusCode(200).extract().path("id");
        verifyEmail(email);
        if (administrator) {
            jdbc.update("UPDATE users SET role = 'ROLE_ADMIN' WHERE id = ?", UUID.fromString(id));
        }
        String token = given().contentType(ContentType.JSON)
                .body(UserLoginDTO.builder().email(email).password("Test-123456").build())
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");
        return new Account(id, token);
    }

    private RequestSpecification request(Account account) {
        return given().header("Authorization", "Bearer " + account.token()).contentType(ContentType.JSON);
    }
}
