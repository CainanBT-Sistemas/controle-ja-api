package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.entities.ClosedTestTester;
import com.cainanbt.softwares.controleja.enums.EffectivePlan;
import com.cainanbt.softwares.controleja.repositories.ClosedTestTesterRepository;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;

@TestPropertySource(properties = "app.config.plus-trial.enabled=true")
class PlusTrialIntegrationTest extends BaseTest {

    private static final String PATH = "/users/me/plus-trial";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ClosedTestTesterRepository testers;

    @Test
    void shouldRequireAuthentication() {
        given().post(PATH).then().statusCode(401);
    }

    @Test
    void shouldOnlyActivateAfterThreeDaysOfAccount() {
        Session session = register();
        age(session, Duration.ofHours(71));

        get(session).then().statusCode(200)
                .body("canActivate", is(false))
                .body("availableAt", notNullValue());
        post(session, PATH).then().statusCode(400);
        entitlements(session).then().body("plan", is("FREE"));

        age(session, Duration.ofHours(73));
        get(session).then().body("canActivate", is(true)).body("availableAt", nullValue());
        post(session, PATH).then().statusCode(200)
                .body("active", is(true))
                .body("canActivate", is(false))
                .body("canExtend", is(false));
        entitlements(session).then().body("plan", is("PLUS"))
                .body("permissions.vehicleModule", is(true));

        long seconds = Duration.between(Instant.now(), expiresAt(session)).toSeconds();
        assertEquals(7 * 24 * 3600, seconds, 60);
        assertEquals("FREE", jdbc.queryForObject("SELECT plan FROM users WHERE id = ?", String.class, session.id));
    }

    @Test
    void shouldBeIdempotentUnderSimultaneousActivationAndExtension() {
        Session session = eligible();

        assertEquals(List.of(200, 200), twice(session, PATH));
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM plus_trials WHERE user_id = ?", Integer.class, session.id));

        Instant end = Instant.now().plus(Duration.ofHours(2));
        setExpiresAt(session, end);
        assertEquals(List.of(200, 200), twice(session, PATH + "/extend"));
        assertEquals(end.plus(Duration.ofDays(7)).getEpochSecond(), expiresAt(session).getEpochSecond(), 1);
    }

    @Test
    void shouldOnlyExtendInTheLastTwentyFourHours() {
        Session session = eligible();
        post(session, PATH + "/extend").then().statusCode(400);
        post(session, PATH).then().statusCode(200);

        setExpiresAt(session, Instant.now().plus(Duration.ofHours(25)));
        get(session).then().body("canExtend", is(false));
        post(session, PATH + "/extend").then().statusCode(400);

        setExpiresAt(session, Instant.now().plus(Duration.ofHours(23)));
        get(session).then().body("canExtend", is(true));
        post(session, PATH + "/extend").then().statusCode(200).body("canExtend", is(false));

        // Cada novo periodo abre outra janela enquanto o teste fechado estiver ativo.
        setExpiresAt(session, Instant.now().plus(Duration.ofHours(1)));
        post(session, PATH + "/extend").then().statusCode(200);
    }

    @Test
    void shouldReturnToFreeAfterExpirationKeepingDataAndNeverActivateAgain() {
        Session session = eligible();
        post(session, PATH).then().statusCode(200);
        for (int index = 0; index < 4; index++) {
            given().header("Authorization", "Bearer " + session.token).contentType(ContentType.JSON)
                    .body("{\"name\":\"Banco " + index + "\",\"type\":\"BANK\",\"initialBalance\":10,\"institution\":\"Banco\"}")
                    .post("/accounts").then().statusCode(200);
        }
        int accounts = accounts(session);

        setExpiresAt(session, Instant.now().minusSeconds(1));
        entitlements(session).then().body("plan", is("FREE"));
        assertEquals(accounts, accounts(session));
        get(session).then().body("active", is(false)).body("ended", is(true))
                .body("canActivate", is(false)).body("canExtend", is(false));
        post(session, PATH).then().statusCode(400);
        post(session, PATH + "/extend").then().statusCode(400);

        // Quem assinou depois nao precisa ser lembrado do teste encerrado.
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE id = ?", session.id);
        get(session).then().body("ended", is(false));
        jdbc.update("UPDATE users SET plan = 'FREE' WHERE id = ?", session.id);

        given().header("Authorization", "Bearer " + session.token)
                .post("/users/" + session.id + "/reset").then().statusCode(200);
        post(session, PATH).then().statusCode(400);
    }

    @Test
    void shouldNeverTouchAPaidPlusPlan() {
        Session session = eligible();
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE id = ?", session.id);

        get(session).then().body("canActivate", is(false)).body("active", is(false));
        post(session, PATH).then().statusCode(400);
        assertEquals(0, jdbc.queryForObject(
                "SELECT count(*) FROM plus_trials WHERE user_id = ?", Integer.class, session.id));
        entitlements(session).then().body("plan", is("PLUS"));
    }

    @Test
    void shouldGrantPlusToTesterFreeAndRefuseTesterPlus() {
        Session free = eligible();
        allow(free, EffectivePlan.TESTER_FREE);
        post(free, PATH).then().statusCode(200).body("active", is(true));
        entitlements(free).then().body("plan", is("TESTER_PLUS"));

        Session plus = eligible();
        allow(plus, EffectivePlan.TESTER_PLUS);
        post(plus, PATH).then().statusCode(400);
    }

    private void allow(Session session, EffectivePlan profile) {
        testers.save(ClosedTestTester.builder()
                .id(ID.generate()).email(session.email).normalizedEmail(session.email)
                .enabled(true).profile(profile).createdAt(DateUtils.getEpochNow()).build());
    }

    private Session register() {
        String email = "trial-" + UUID.randomUUID() + "@test.com";
        given().contentType(ContentType.JSON)
                .body(java.util.Map.of("email", email, "username", "Trial", "password", "123456"))
                .post("/users/register").then().statusCode(200);
        verifyEmail(email);
        Response login = given().contentType(ContentType.JSON)
                .body(UserLoginDTO.builder().email(email).password("123456").build())
                .post("/auth");
        login.then().statusCode(200);
        return new Session(UUID.fromString(login.path("id")), email, login.path("tokens.accessToken"));
    }

    private Session eligible() {
        Session session = register();
        age(session, Duration.ofDays(4));
        return session;
    }

    private void age(Session session, Duration age) {
        jdbc.update("UPDATE users SET created_at = ? WHERE id = ?",
                DateUtils.getEpochNow() - age.toMillis(), session.id);
    }

    private Instant expiresAt(Session session) {
        return jdbc.queryForObject("SELECT expires_at FROM plus_trials WHERE user_id = ?",
                Timestamp.class, session.id).toInstant();
    }

    private void setExpiresAt(Session session, Instant instant) {
        jdbc.update("UPDATE plus_trials SET expires_at = ? WHERE user_id = ?", Timestamp.from(instant), session.id);
    }

    private int accounts(Session session) {
        return jdbc.queryForObject("SELECT count(*) FROM accounts WHERE user_id = ? AND deleted_at IS NULL",
                Integer.class, session.id);
    }

    private Response get(Session session) {
        return given().header("Authorization", "Bearer " + session.token).get(PATH);
    }

    private Response post(Session session, String path) {
        return given().header("Authorization", "Bearer " + session.token).post(path);
    }

    private Response entitlements(Session session) {
        return given().header("Authorization", "Bearer " + session.token).get("/users/me/entitlements");
    }

    private List<Integer> twice(Session session, String path) {
        CompletableFuture<Integer> first = CompletableFuture.supplyAsync(() -> post(session, path).statusCode());
        CompletableFuture<Integer> second = CompletableFuture.supplyAsync(() -> post(session, path).statusCode());
        return List.of(first.join(), second.join());
    }

    private record Session(UUID id, String email, String token) {
    }
}
