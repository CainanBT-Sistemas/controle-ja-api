package com.cainanbt.softwares.controleja.services.push;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;

/** FCM HTTP v1. Sem arquivo de credencial o envio e apenas simulado. */
@Slf4j
@Component
public class FcmPushSender implements PushSender {
    private static final URI OAUTH_URL = URI.create("https://oauth2.googleapis.com/token");
    private static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final String TITLE = "Controle Já";
    private static final String BODY = "Você tem uma nova mensagem do Controle Já";

    private final ObjectMapper mapper;
    private final String credentialFile;
    private final ClientHttpRequestFactory transport;
    private final Clock clock;
    private String accessToken;
    private String projectId;
    private Instant refreshAt = Instant.EPOCH;

    @Autowired
    public FcmPushSender(ObjectMapper mapper,
                         @Value("${app.push.firebase.service-account-file:}") String credentialFile) {
        this(mapper, credentialFile, timedTransport(), Clock.systemUTC());
    }

    FcmPushSender(ObjectMapper mapper, String credentialFile, ClientHttpRequestFactory transport, Clock clock) {
        this.mapper = mapper;
        this.credentialFile = credentialFile;
        this.transport = transport;
        this.clock = clock;
    }

    @Override
    public Result send(String token, PushKind kind) {
        return send(token, kind, BODY);
    }

    @Override
    public synchronized Result send(String token, PushKind kind, String body) {
        if (credentialFile.isBlank()) {
            log.info("push_simulated kind={}", kind.value());
            return Result.SENT;
        }
        try {
            authenticate();
            return deliver(token, kind, body);
        } catch (IOException | GeneralSecurityException | JOSEException | RuntimeException exception) {
            log.error("push_send_failed kind={} exception={}", kind.value(), exception.getClass().getSimpleName());
            return Result.FAILED;
        }
    }

    private Result deliver(String token, PushKind kind, String text) throws IOException {
        URI url = UriComponentsBuilder.fromUriString("https://fcm.googleapis.com/v1/projects")
                .pathSegment(projectId, "messages:send").build().toUri();
        String body = mapper.writeValueAsString(Map.of("message", Map.of(
                "token", token,
                "notification", Map.of("title", TITLE, "body", text),
                "data", Map.of("kind", kind.value()))));
        try (ClientHttpResponse response = post(url, MediaType.APPLICATION_JSON, body, accessToken)) {
            int status = response.getStatusCode().value();
            if (status >= 200 && status < 300) {
                return Result.SENT;
            }
            if (status == 401) {
                accessToken = null;
            }
            if ((status == 400 || status == 404) && rejectsToken(response)) {
                return Result.INVALID_TOKEN;
            }
            log.warn("push_send_rejected kind={} status={}", kind.value(), status);
            return Result.FAILED;
        }
    }

    // Um 400/404 generico (payload ou projeto errado) nao pode apagar os tokens.
    private boolean rejectsToken(ClientHttpResponse response) {
        try {
            for (JsonNode detail : mapper.readTree(response.getBody()).path("error").path("details")) {
                if ("UNREGISTERED".equals(string(detail, "errorCode"))) {
                    return true;
                }
                for (JsonNode violation : detail.path("fieldViolations")) {
                    if ("message.token".equals(string(violation, "field"))) {
                        return true;
                    }
                }
            }
            return false;
        } catch (IOException | JacksonException exception) {
            return false;
        }
    }

    private void authenticate() throws IOException, GeneralSecurityException, JOSEException {
        Instant now = clock.instant();
        if (accessToken != null && now.isBefore(refreshAt)) {
            return;
        }
        JsonNode account = mapper.readTree(Files.readString(Path.of(credentialFile)));
        projectId = required(account, "project_id");
        String form = "grant_type=urn%3Aietf%3Aparams%3Aoauth%3Agrant-type%3Ajwt-bearer&assertion="
                + URLEncoder.encode(assertion(account, now), StandardCharsets.UTF_8);
        try (ClientHttpResponse response = post(OAUTH_URL, MediaType.APPLICATION_FORM_URLENCODED, form, null)) {
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new IllegalStateException("Push authentication rejected");
            }
            JsonNode result = mapper.readTree(response.getBody());
            accessToken = required(result, "access_token");
            refreshAt = now.plusSeconds(Math.max(0, result.path("expires_in").asLong(0) - 30));
        }
    }

    private String assertion(JsonNode account, Instant now) throws GeneralSecurityException, JOSEException {
        byte[] pkcs8 = Base64.getDecoder().decode(required(account, "private_key")
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", ""));
        RSAPrivateKey key = (RSAPrivateKey) KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        var claims = new JWTClaimsSet.Builder().issuer(required(account, "client_email"))
                .audience(OAUTH_URL.toString()).claim("scope", SCOPE).issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(3600))).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private ClientHttpResponse post(URI url, MediaType type, String body, String bearer) throws IOException {
        var request = transport.createRequest(url, HttpMethod.POST);
        if (bearer != null) {
            request.getHeaders().setBearerAuth(bearer);
        }
        request.getHeaders().setContentType(type);
        request.getBody().write(body.getBytes(StandardCharsets.UTF_8));
        return request.execute();
    }

    private static String required(JsonNode node, String field) {
        String value = string(node, field);
        if (value == null) {
            throw new IllegalStateException("Missing field " + field);
        }
        return value;
    }

    private static String string(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() && !value.stringValue().isBlank() ? value.stringValue() : null;
    }

    private static ClientHttpRequestFactory timedTransport() {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        return factory;
    }
}
