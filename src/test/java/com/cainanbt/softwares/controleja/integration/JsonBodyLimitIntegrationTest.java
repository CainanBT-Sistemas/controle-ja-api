package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;
import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonBodyLimitIntegrationTest extends BaseTest {
    private static final String HUGE = "{\"email\":\"" + "a".repeat(1_100_000) + "\",\"password\":\"x\"}";

    @Test
    void rejectsLargeJsonWithDeclaredLength() {
        given().contentType(ContentType.JSON).body(HUGE).post("/auth").then().statusCode(413)
                .body("code", is(413));
    }

    @Test
    void rejectsLargeChunkedJson() throws Exception {
        var request = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + RestAssured.port + "/controle_ja_api/v1/auth"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofInputStream(
                        () -> new ByteArrayInputStream(HUGE.getBytes(StandardCharsets.UTF_8))))
                .build();

        var client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
        assertEquals(413, client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void rejectsEmailLongerThan254Characters() {
        given().contentType(ContentType.JSON)
                .body("{\"email\":\"" + "a".repeat(250) + "@x.com\",\"password\":\"x\"}")
                .post("/auth").then().statusCode(400);
    }
}
