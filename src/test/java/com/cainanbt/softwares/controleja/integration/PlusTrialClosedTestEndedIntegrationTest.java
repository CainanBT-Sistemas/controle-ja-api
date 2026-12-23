package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

@TestPropertySource(properties = "app.config.plus-trial.enabled=false")
class PlusTrialClosedTestEndedIntegrationTest extends BaseTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldKeepGrantedAccessWithoutActivationsOrExtensions() {
        String email = "ended-" + UUID.randomUUID() + "@test.com";
        given().contentType(ContentType.JSON)
                .body(java.util.Map.of("email", email, "username", "Trial", "password", "123456"))
                .post("/users/register").then().statusCode(200);
        verifyEmail(email);
        Response login = given().contentType(ContentType.JSON)
                .body(UserLoginDTO.builder().email(email).password("123456").build())
                .post("/auth");
        UUID id = UUID.fromString(login.path("id"));
        String token = "Bearer " + login.path("tokens.accessToken");
        jdbc.update("UPDATE users SET created_at = ? WHERE id = ?",
                DateUtils.getEpochNow() - Duration.ofDays(4).toMillis(), id);

        given().header("Authorization", token).get("/users/me/plus-trial").then()
                .body("canActivate", is(false)).body("availableAt", nullValue());
        given().header("Authorization", token).post("/users/me/plus-trial").then().statusCode(400);

        jdbc.update("INSERT INTO plus_trials (user_id, started_at, expires_at) VALUES (?, ?, ?)",
                id, Timestamp.from(Instant.now()), Timestamp.from(Instant.now().plus(Duration.ofHours(2))));

        given().header("Authorization", token).get("/users/me/entitlements").then().body("plan", is("PLUS"));
        given().header("Authorization", token).get("/users/me/plus-trial").then()
                .body("active", is(true)).body("canExtend", is(false));
        given().header("Authorization", token).post("/users/me/plus-trial/extend").then().statusCode(400);
    }
}
