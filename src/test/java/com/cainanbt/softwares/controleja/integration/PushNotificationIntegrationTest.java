package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.services.AccountActionEmailSender;
import com.cainanbt.softwares.controleja.services.push.PushKind;
import com.cainanbt.softwares.controleja.services.push.PushSender;
import com.cainanbt.softwares.controleja.services.retention.PendingAccountPurgeService;
import com.cainanbt.softwares.controleja.workers.PushTokenCleanupWorker;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

@Import(PushNotificationIntegrationTest.FakeSenderConfig.class)
class PushNotificationIntegrationTest extends BaseTest {
    record Sent(String token, PushKind kind) {}

    static class FakeSender implements PushSender {
        final List<Sent> sent = new CopyOnWriteArrayList<>();
        final Map<String, Result> results = new ConcurrentHashMap<>();
        final Set<String> exploding = ConcurrentHashMap.newKeySet();

        @Override
        public Result send(String token, PushKind kind) {
            if (exploding.contains(token)) {
                throw new IllegalStateException("fcm down");
            }
            sent.add(new Sent(token, kind));
            return results.getOrDefault(token, Result.SENT);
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

    private static final String TOKENS = "/push/tokens";
    private static final String PREFERENCES = "/push/preferences";

    @Autowired JdbcTemplate jdbc;
    @Autowired FakeSender sender;
    @Autowired PendingAccountPurgeService purgeService;
    @Autowired PushTokenCleanupWorker cleanupWorker;
    @Autowired @Qualifier("pushExecutor") Executor pushExecutor;
    @MockitoBean AccountActionEmailSender accountEmailSender;
    @MockitoBean JavaMailSender mailSender;

    /** Avisos nao sao entidades: a tabela vem da migration e sai ao fim para os outros testes. */
    @BeforeEach
    void noticeTables() {
        dropNoticeTables();
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V15__internal_notices.sql"))
                .execute(jdbc.getDataSource());
        jdbc.update("DELETE FROM push_tokens");
        jdbc.update("DELETE FROM push_preferences");
        sender.sent.clear();
        sender.results.clear();
        sender.exploding.clear();
    }

    @AfterEach
    void dropNoticeTables() {
        jdbc.execute("DROP TABLE IF EXISTS internal_notice_reads, internal_notices");
    }

    @Test
    void registersTokensForOneOwnerAndOnlyTheOwnerRemovesThem() {
        var first = account(false);
        var second = account(false);
        given().contentType(ContentType.JSON).body(Map.of("token", "t", "platform", "android"))
                .post(TOKENS).then().statusCode(401);
        request(first).body(Map.of("token", " ", "platform", "android")).post(TOKENS).then().statusCode(400);
        request(first).body(Map.of("token", "t", "platform", "ios")).post(TOKENS).then().statusCode(400);
        request(first).body(Map.of("token", "x".repeat(513), "platform", "android")).post(TOKENS)
                .then().statusCode(400);

        register(first, "shared");
        register(first, "shared");
        register(second, "shared");
        assertEquals(0, tokens(first));
        assertEquals(1, tokens(second));

        remove(first, "shared");
        assertEquals(1, tokens(second));
        remove(second, "shared");
        remove(second, "shared");
        assertEquals(0, tokens(second));
    }

    @Test
    void readsAndChangesPreferences() {
        var user = account(false);
        request(user).get(PREFERENCES).then().statusCode(200)
                .body("promotions", is(false)).body("supportReplies", is(true));
        preferences(user, false, true);
        request(user).get(PREFERENCES).then().statusCode(200)
                .body("promotions", is(false)).body("supportReplies", is(true));
        preferences(user, true, false);
        request(user).get(PREFERENCES).then().statusCode(200)
                .body("promotions", is(true)).body("supportReplies", is(false));
        request(user).body(Map.of("promotions", true)).put(PREFERENCES).then().statusCode(400);
    }

    @Test
    void noticeReachesEveryDeviceOnceADayAndRespectsPreference() {
        var operator = account(true);
        var reader = account(false);
        var muted = account(false);
        register(reader, "phone");
        register(reader, "tablet");
        preferences(reader, true, true);
        register(muted, "muted");
        preferences(muted, false, true);

        publish(operator, null);
        assertEquals(Set.of(new Sent("phone", PushKind.NOTICE), new Sent("tablet", PushKind.NOTICE)),
                Set.copyOf(drained()));
        assertEquals(2, drained().size());

        sender.sent.clear();
        publish(operator, null);
        publish(operator, reader.id());
        preferences(reader, true, true);
        publish(operator, null);
        assertEquals(List.of(), drained());

        jdbc.update("UPDATE push_preferences SET last_promotion_on = last_promotion_on - 1 WHERE user_id = ?",
                UUID.fromString(reader.id()));
        publish(operator, reader.id());
        assertEquals(2, drained().size());
    }

    @Test
    void accountAndLegalNoticesIgnoreThePromotionSwitchAndTheDailyQuota() {
        var operator = account(true);
        var muted = account(false);
        register(muted, "muted");
        preferences(muted, false, true);

        publish(operator, muted.id(), "ACCOUNT");
        publish(operator, muted.id(), "LEGAL");
        publish(operator, null, "LEGAL");
        assertEquals(3, drained().size());

        sender.sent.clear();
        preferences(muted, true, true);
        publish(operator, muted.id(), "ACCOUNT");
        publish(operator, muted.id(), "PROMOTION");
        assertEquals(2, drained().size());

        sender.sent.clear();
        publish(operator, muted.id(), "PROMOTION");
        assertEquals(List.of(), drained());
    }

    @Test
    void directedNoticeReachesOnlyTheRecipient() {
        var operator = account(true);
        var reader = account(false);
        var other = account(false);
        register(reader, "reader");
        register(other, "other");
        preferences(reader, true, true);
        preferences(other, true, true);

        publish(operator, reader.id());

        assertEquals(List.of(new Sent("reader", PushKind.NOTICE)), drained());
    }

    @Test
    void supportReplyIsUnlimitedAndHasItsOwnPreference() {
        var operator = account(true);
        var user = account(false);
        register(user, "device");
        preferences(user, false, true);
        String ticket = ticket(user);

        answer(operator, ticket);
        answer(operator, ticket);
        assertEquals(List.of(new Sent("device", PushKind.SUPPORT), new Sent("device", PushKind.SUPPORT)), drained());

        sender.sent.clear();
        preferences(user, true, false);
        answer(operator, ticket);
        assertEquals(List.of(), drained());
    }

    @Test
    void removesOnlyInvalidTokensAndSenderFailureNeverBreaksTheRequest() {
        var operator = account(true);
        var user = account(false);
        register(user, "dead");
        register(user, "flaky");
        register(user, "boom");
        preferences(user, true, true);
        sender.results.put("dead", PushSender.Result.INVALID_TOKEN);
        sender.results.put("flaky", PushSender.Result.FAILED);
        sender.exploding.add("boom");
        String ticket = ticket(user);

        answer(operator, ticket);
        drained();
        publish(operator, user.id());
        drained();

        assertEquals(List.of("boom", "flaky"), jdbc.queryForList(
                "SELECT token FROM push_tokens ORDER BY token", String.class));
        assertEquals(2, sender.sent.stream().filter(sent -> sent.token().equals("flaky")).count());
    }

    @Test
    void resetAndDeletionKeepPreferencesAndOnlyThePurgeRemovesThem() {
        var reset = account(false);
        register(reset, "reset");
        preferences(reset, false, false);
        request(reset).post("/users/" + reset.id() + "/reset").then().statusCode(200);
        assertEquals(0, tokens(reset));
        assertEquals(1, preferenceRows(reset));

        var deleted = account(false);
        register(deleted, "deleted");
        preferences(deleted, false, false);
        request(deleted).delete("/users/" + deleted.id()).then().statusCode(200);
        assertEquals(0, tokens(deleted));
        assertEquals(1, preferenceRows(deleted));

        var purged = account(false);
        register(purged, "purged");
        preferences(purged, false, false);
        jdbc.update("UPDATE users SET deleted_at = 1 WHERE id = ?", UUID.fromString(purged.id()));
        purgeService.purge(2, false, 100, 10);
        assertEquals(0, tokens(purged) + preferenceRows(purged));
    }

    @Test
    void promotionsStayOffUntilTheUserTurnsThemOn() {
        var operator = account(true);
        var user = account(false);
        register(user, "device");
        request(user).get(PREFERENCES).then().statusCode(200)
                .body("promotions", is(false)).body("supportReplies", is(true));

        publish(operator, null);
        assertEquals(List.of(), drained());
        answer(operator, ticket(user));
        assertEquals(List.of(new Sent("device", PushKind.SUPPORT)), drained());
    }

    @Test
    void keepsOnlyTheTenMostRecentTokensPerUser() {
        var user = account(false);
        for (int i = 0; i < 10; i++) {
            register(user, "old-" + i);
            jdbc.update("UPDATE push_tokens SET last_seen_at = ? WHERE token = ?", i + 1L, "old-" + i);
        }
        register(user, "new");

        assertEquals(10, tokens(user));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM push_tokens WHERE token = 'old-0'",
                Integer.class));
    }

    @Test
    void cleanupRemovesTokensUnusedForMoreThanNinetyDays() {
        var user = account(false);
        register(user, "stale");
        register(user, "recent");
        long now = System.currentTimeMillis();
        long day = Duration.ofDays(1).toMillis();
        jdbc.update("UPDATE push_tokens SET last_seen_at = ? WHERE token = 'stale'", now - 91 * day);
        jdbc.update("UPDATE push_tokens SET last_seen_at = ? WHERE token = 'recent'", now - 89 * day);

        cleanupWorker.removeStaleTokens();

        assertEquals(List.of("recent"), jdbc.queryForList("SELECT token FROM push_tokens", String.class));
    }

    private List<Sent> drained() {
        CompletableFuture.runAsync(() -> { }, pushExecutor).orTimeout(10, TimeUnit.SECONDS).join();
        return List.copyOf(sender.sent);
    }

    private void register(Account account, String token) {
        request(account).body(Map.of("token", token, "platform", "android")).post(TOKENS).then().statusCode(204);
    }

    private void remove(Account account, String token) {
        request(account).body(Map.of("token", token)).delete(TOKENS).then().statusCode(204);
    }

    private void preferences(Account account, boolean promotions, boolean supportReplies) {
        request(account).body(Map.of("promotions", promotions, "supportReplies", supportReplies))
                .put(PREFERENCES).then().statusCode(200)
                .body("promotions", is(promotions)).body("supportReplies", is(supportReplies));
    }

    private void publish(Account operator, String recipientId) {
        publish(operator, recipientId, "PROMOTION");
    }

    private void publish(Account operator, String recipientId, String type) {
        var body = new java.util.HashMap<String, Object>(Map.of("title", "Oferta", "body", "Texto", "type", type));
        if (recipientId != null) {
            body.put("recipientId", recipientId);
        }
        request(operator).body(body).post("/notices").then().statusCode(201);
    }

    private String ticket(Account account) {
        return request(account).body(Map.of("type", "PROBLEMA", "title", "Título", "description", "Descrição",
                        "appVersion", "1.0.10+11", "environment", "dev", "platform", "android"))
                .post("/support/tickets").then().statusCode(201).extract().path("id");
    }

    private void answer(Account operator, String ticketId) {
        request(operator).body(Map.of("response", "Respondido."))
                .put("/admin/support/tickets/" + ticketId + "/response").then().statusCode(200);
    }

    private int tokens(Account account) {
        return count("push_tokens", account);
    }

    private int preferenceRows(Account account) {
        return count("push_preferences", account);
    }

    private int count(String table, Account account) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?",
                Integer.class, UUID.fromString(account.id()));
    }

    private record Account(String id, String token) {}

    private Account account(boolean administrator) {
        String email = "push-" + UUID.randomUUID() + "@test.com";
        var registration = new InsertUpdateUserDTO();
        registration.setUsername("Teste de push");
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
