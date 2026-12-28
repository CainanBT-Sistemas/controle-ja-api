package com.cainanbt.softwares.controleja.services.push;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class FcmPushSenderTest {
    private static final String OAUTH = "https://oauth2.googleapis.com/token";
    private static final String SEND = "https://fcm.googleapis.com/v1/projects/demo-project/messages:send";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path folder;
    private final ObjectMapper mapper = new ObjectMapper();
    private final RestTemplate template = new RestTemplate();
    private MockRestServiceServer google;
    private FcmPushSender sender;

    @BeforeEach
    void initialize() throws Exception {
        google = MockRestServiceServer.bindTo(template).build();
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var key = generator.generateKeyPair().getPrivate().getEncoded();
        Path file = folder.resolve("account.json");
        Files.writeString(file, mapper.writeValueAsString(Map.of(
                "project_id", "demo-project",
                "client_email", "push@example.iam.gserviceaccount.com",
                "private_key", "-----BEGIN PRIVATE KEY-----\n" + Base64.getEncoder().encodeToString(key)
                        + "\n-----END PRIVATE KEY-----")));
        sender = sender(file.toString());
    }

    @Test
    void sendsGenericMessageReusingTheAccessToken() {
        oauth();
        for (String kind : new String[]{"notice", "support"}) {
            google.expect(once(), requestTo(SEND)).andExpect(method(HttpMethod.POST))
                    .andExpect(header("Authorization", "Bearer access"))
                    .andExpect(content().json("""
                            {"message":{"token":"device","notification":{"title":"Controle Já",
                            "body":"Você tem uma nova mensagem do Controle Já"},"data":{"kind":"%s"}}}
                            """.formatted(kind)))
                    .andRespond(withSuccess("{\"name\":\"m\"}", MediaType.APPLICATION_JSON));
        }

        assertThat(sender.send("device", PushKind.NOTICE)).isEqualTo(PushSender.Result.SENT);
        assertThat(sender.send("device", PushKind.SUPPORT)).isEqualTo(PushSender.Result.SENT);
        google.verify();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            404 | {"error":{"details":[{"errorCode":"UNREGISTERED"}]}} | INVALID_TOKEN
            400 | {"error":{"details":[{"errorCode":"INVALID_ARGUMENT"},{"fieldViolations":[{"field":"message.token"}]}]}} | INVALID_TOKEN
            400 | {"error":{"details":[{"errorCode":"INVALID_ARGUMENT"},{"fieldViolations":[{"field":"message.data"}]}]}} | FAILED
            403 | {"error":{"details":[{"errorCode":"SENDER_ID_MISMATCH"}]}} | FAILED
            404 | {"error":{"status":"NOT_FOUND"}} | FAILED
            503 | not json | FAILED
            """)
    void onlyTheTokenErrorsMarkTheTokenAsInvalid(int status, String body, PushSender.Result expected) {
        oauth();
        google.expect(once(), requestTo(SEND))
                .andRespond(withStatus(HttpStatus.valueOf(status)).body(body).contentType(MediaType.APPLICATION_JSON));

        assertThat(sender.send("device", PushKind.NOTICE)).isEqualTo(expected);
    }

    @Test
    void simulatesWithoutCredentialAndFailsSafelyWithAnUnreadableOne() {
        assertThat(sender("").send("device", PushKind.NOTICE)).isEqualTo(PushSender.Result.SENT);
        assertThat(sender(folder.resolve("missing.json").toString()).send("device", PushKind.NOTICE))
                .isEqualTo(PushSender.Result.FAILED);
        google.verify();
    }

    private FcmPushSender sender(String file) {
        return new FcmPushSender(mapper, file, template.getRequestFactory(), CLOCK);
    }

    private void oauth() {
        google.expect(once(), requestTo(OAUTH)).andRespond(withSuccess(
                "{\"access_token\":\"access\",\"expires_in\":3600}", MediaType.APPLICATION_JSON));
    }
}
