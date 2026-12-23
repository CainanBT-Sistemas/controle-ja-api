package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.configs.AccountActionProperties;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.services.AccountActionEmailSender;
import com.cainanbt.softwares.controleja.services.retention.PendingAccountPurgeService;
import com.cainanbt.softwares.controleja.services.support.SupportTicketAnswered;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.zip.CRC32;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.emptyOrNullString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Import(SupportTicketControllerTest.AnsweredEvents.class)
@ExtendWith(OutputCaptureExtension.class)
class SupportTicketControllerTest extends BaseTest {
    @TestConfiguration
    static class AnsweredEvents {
        static final List<SupportTicketAnswered> RECEIVED = new CopyOnWriteArrayList<>();

        @EventListener
        void on(SupportTicketAnswered event) {
            RECEIVED.add(event);
        }
    }

    private static final String TICKETS = "/support/tickets";
    private static final String ADMIN = "/admin/support/tickets";

    @Autowired JdbcTemplate jdbc;
    @Autowired AccountActionProperties mailProperties;
    @Autowired PendingAccountPurgeService purgeService;
    @MockitoBean AccountActionEmailSender accountEmailSender;
    @MockitoBean JavaMailSender mailSender;

    @BeforeEach
    void mail() {
        when(mailSender.createMimeMessage()).thenAnswer(call -> new MimeMessage((jakarta.mail.Session) null));
    }

    @Test
    void createsTicketWithAppContractAndEmailsSupport() throws Exception {
        var user = account(false);
        var created = request(user).body(body("Tela\r\ntrava")).post(TICKETS).then().statusCode(201)
                .body("id", notNullValue())
                .body("number", notNullValue())
                .body("type", is("PROBLEMA"))
                .body("description", is("Ao salvar o lançamento"))
                .body("screen", is("Lançamentos"))
                .body("status", is("ABERTO"))
                .body("createdAt", greaterThan(1_700_000_000_000L))
                .body("response", nullValue())
                .body("respondedAt", nullValue())
                .extract().jsonPath();

        var sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, timeout(5000)).send(sent.capture());
        MimeMessage message = sent.getValue();
        assertEquals("[Controle Já] Problema #" + created.getLong("number") + " - Tela trava", message.getSubject());
        assertEquals("controlejasuporte@gmail.com",
                message.getRecipients(Message.RecipientType.TO)[0].toString());
        assertEquals(user.email(), message.getReplyTo()[0].toString());
    }

    @Test
    void listsOnlyOwnTicketsNewestFirst() {
        var user = account(false);
        var other = account(false);
        String first = create(user);
        String second = create(user);
        jdbc.update("UPDATE support_tickets SET created_at = created_at - 1000 WHERE id = ?", UUID.fromString(first));
        create(other);

        request(user).get(TICKETS).then().statusCode(200).body("id", contains(second, first));
        given().get(TICKETS).then().statusCode(401);
    }

    @Test
    void validatesFieldsAndLimitsTicketsPerHour() {
        var user = account(false);
        request(user).body(body("x".repeat(121))).post(TICKETS).then().statusCode(400);
        var missing = body("Título");
        missing.remove("description");
        request(user).body(missing).post(TICKETS).then().statusCode(400);
        var badType = body("Título");
        badType.put("type", "OUTRO");
        request(user).body(badType).post(TICKETS).then().statusCode(400);

        for (int i = 0; i < 5; i++) {
            create(user);
        }
        request(user).body(body("Mais um")).post(TICKETS).then().statusCode(429)
                .body("message", not(emptyOrNullString()));
    }

    @Test
    void keepsTicketWhenEmailFails() {
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));
        var user = account(false);
        String id = create(user);
        verify(mailSender, timeout(5000)).send(any(MimeMessage.class));

        request(user).get(TICKETS).then().statusCode(200).body("id", contains(id));
    }

    @Test
    void emailsSanitizedImagesAndEnforcesTotalOfThree() throws Exception {
        var user = account(false);
        var operator = account(true);
        String id = create(user);
        verify(mailSender, timeout(5000)).send(any(MimeMessage.class));
        clearInvocations(mailSender);

        byte[] photo = withExif(image("jpg", 40, 20), 6);
        attach(user, id, photo, image("png", 10, 10)).then().statusCode(202);

        var sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(sent.capture());
        assertEquals(user.email(), sent.getValue().getReplyTo()[0].toString());
        Multipart parts = (Multipart) sent.getValue().getContent();
        assertEquals(3, parts.getCount(), "text plus two images");
        byte[] attached = parts.getBodyPart(1).getInputStream().readAllBytes();
        assertFalse(new String(attached, StandardCharsets.ISO_8859_1).contains("Exif"));
        BufferedImage rewritten = ImageIO.read(new ByteArrayInputStream(attached));
        assertEquals(20, rewritten.getWidth(), "orientation must be applied before removing EXIF");
        assertEquals(40, rewritten.getHeight());

        attach(user, id, image("png", 5, 5), image("png", 5, 5)).then().statusCode(400)
                .body("message", containsString("3"));
        attach(user, id, image("png", 5, 5)).then().statusCode(202);
        attach(user, id, "invalida".getBytes()).then().statusCode(400)
                .body("message", containsString("3 imagens"));

        request(operator).get(ADMIN + "/" + id).then().statusCode(200)
                .body("attachmentCount", is(3))
                .body("user.email", is(user.email()));
    }

    @Test
    void reportsUndeliveredImagesAndAllowsResending() throws Exception {
        var user = account(false);
        String id = create(user);
        verify(mailSender, timeout(5000)).send(any(MimeMessage.class));
        byte[] png = image("png", 5, 5);

        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));
        attach(user, id, png, png, png).then().statusCode(503)
                .body("message", containsString("reenviar"));
        assertEquals(0, attachments(id));

        mailProperties.setEmailEnabled(false);
        try {
            attach(user, id, png).then().statusCode(503);
        } finally {
            mailProperties.setEmailEnabled(true);
        }
        assertEquals(0, attachments(id));
        request(user).get(TICKETS).then().statusCode(200).body("id", contains(id));

        doNothing().when(mailSender).send(any(MimeMessage.class));
        attach(user, id, png, png, png).then().statusCode(202);
        assertEquals(3, attachments(id));
    }

    @Test
    void rejectsInvalidImagesAndOtherUsersTickets() throws Exception {
        var user = account(false);
        var other = account(false);
        String id = create(user);

        attach(other, id, image("png", 5, 5)).then().statusCode(404);
        attach(other, id, "invalida".getBytes()).then().statusCode(404);
        attach(user, UUID.randomUUID().toString(), image("png", 5, 5)).then().statusCode(404);
        attach(user, id, "isto nao e imagem".getBytes()).then().statusCode(400);
        attach(user, id, image("gif", 5, 5)).then().statusCode(400);
        attach(user, id, hugePngHeader()).then().statusCode(400);
        attach(user, id, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0}).then().statusCode(400);
        attach(user, id, padded(image("png", 5, 5), 2 * 1024 * 1024 + 1)).then().statusCode(400)
                .body("message", containsString("2 MB"));
        attach(user, id, new byte[4 * 1024 * 1024]).then().statusCode(413)
                .body("message", containsString("2 MB"));
        request(user).contentType("multipart/form-data")
                .multiPart("other", "a.png", image("png", 5, 5))
                .post(TICKETS + "/" + id + "/attachments").then().statusCode(400);
        assertEquals(0, attachments(id));

        attach(user, id, padded(image("png", 5, 5), 2 * 1024 * 1024)).then().statusCode(202);
        assertEquals(1, attachments(id));
    }

    @Test
    void simultaneousUploadsCannotExceedThreeImages() throws Exception {
        var user = account(false);
        String id = create(user);
        byte[] png = image("png", 5, 5);
        var first = CompletableFuture.supplyAsync(() -> attach(user, id, png, png).statusCode());
        var second = CompletableFuture.supplyAsync(() -> attach(user, id, png, png).statusCode());

        assertEquals(List.of(202, 400), Stream.of(first.join(), second.join()).sorted().toList());
        assertEquals(2, attachments(id));
    }

    @Test
    void restrictsAdminEndpointsAndAnswersTickets() {
        var user = account(false);
        var operator = account(true);
        String id = create(user);
        for (String path : new String[]{ADMIN, ADMIN + "/" + id}) {
            given().get(path).then().statusCode(401);
            request(user).get(path).then().statusCode(403);
        }
        request(user).body(Map.of("response", "x")).put(ADMIN + "/" + id + "/response").then().statusCode(403);
        request(user).body(Map.of("status", "FECHADO")).put(ADMIN + "/" + id + "/status").then().statusCode(403);

        request(operator).queryParam("status", "ABERTO").queryParam("size", 100).get(ADMIN).then().statusCode(200)
                .body("items.status", everyItem(is("ABERTO")))
                .body("page", is(0))
                .body("size", is(100))
                .body("totalItems", greaterThanOrEqualTo(1))
                .body("totalPages", greaterThanOrEqualTo(1));
        request(operator).get(ADMIN + "/" + UUID.randomUUID()).then().statusCode(404);

        request(operator).body(Map.of("response", " ")).put(ADMIN + "/" + id + "/response").then().statusCode(400);
        request(operator).body(Map.of("response", "Corrigido na próxima versão."))
                .put(ADMIN + "/" + id + "/response").then().statusCode(200).body("status", is("RESPONDIDO"));
        assertEquals(1, AnsweredEvents.RECEIVED.stream()
                .filter(event -> event.ticketId().toString().equals(id)
                        && event.userId().toString().equals(user.id()))
                .count());
        request(user).get(TICKETS).then().statusCode(200)
                .body("[0].response", is("Corrigido na próxima versão."))
                .body("[0].respondedAt", greaterThan(1_700_000_000_000L));

        request(operator).body(Map.of("status", "FECHADO")).put(ADMIN + "/" + id + "/status")
                .then().statusCode(200).body("status", is("FECHADO"));
    }

    @Test
    void auditsAdminAccessWithoutContentOrEmail(CapturedOutput output) {
        var user = account(false);
        var operator = account(true);
        String id = create(user);

        request(operator).get(ADMIN + "/" + id).then().statusCode(200);
        request(operator).body(Map.of("response", "Texto sigiloso")).put(ADMIN + "/" + id + "/response")
                .then().statusCode(200);
        request(operator).body(Map.of("status", "FECHADO")).put(ADMIN + "/" + id + "/status").then().statusCode(200);

        List<String> audit = output.getOut().lines().filter(line -> line.contains("support_admin_audit"))
                .filter(line -> line.contains(id)).toList();
        assertEquals(3, audit.size());
        for (String action : new String[]{"find", "answer", "change_status"}) {
            assertTrue(audit.stream().anyMatch(line ->
                    line.contains("adminId=" + operator.id() + " action=" + action + " ticketId=" + id)));
        }
        assertTrue(audit.stream().noneMatch(line ->
                line.contains("sigiloso") || line.contains(user.email()) || line.contains(operator.email())));
    }

    @Test
    void resetAndPurgeRemoveTickets() throws Exception {
        var user = account(false);
        String id = create(user);
        attach(user, id, image("png", 5, 5)).then().statusCode(202);
        request(user).post("/users/" + user.id() + "/reset").then().statusCode(200);
        assertEquals(0, tickets(user));

        create(user);
        jdbc.update("UPDATE users SET deleted_at = 1 WHERE id = ?", UUID.fromString(user.id()));
        purgeService.purge(2, false, 100, 10);
        assertEquals(0, tickets(user));
    }

    private int tickets(Account user) {
        return jdbc.queryForObject("SELECT count(*) FROM support_tickets WHERE user_id = ?",
                Integer.class, UUID.fromString(user.id()));
    }

    private int attachments(String ticketId) {
        return jdbc.queryForObject("SELECT attachment_count FROM support_tickets WHERE id = ?",
                Integer.class, UUID.fromString(ticketId));
    }

    private static Map<String, Object> body(String title) {
        return new HashMap<>(Map.of("type", "PROBLEMA", "title", title, "description", "Ao salvar o lançamento",
                "screen", "Lançamentos", "appVersion", "1.0.10+11", "environment", "dev", "platform", "android"));
    }

    private String create(Account account) {
        return request(account).body(body("Título")).post(TICKETS).then().statusCode(201).extract().path("id");
    }

    private io.restassured.response.Response attach(Account account, String ticketId, byte[]... images) {
        var request = given().header("Authorization", "Bearer " + account.token());
        for (byte[] image : images) {
            request.multiPart("images", "print.png", image, "image/png");
        }
        return request.post(TICKETS + "/" + ticketId + "/attachments");
    }

    private static byte[] image(String format, int width, int height) throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, output);
        return output.toByteArray();
    }

    private static byte[] padded(byte[] image, int size) {
        return Arrays.copyOf(image, size);
    }

    /** Inserts an APP1 Exif segment holding only the orientation tag. */
    private static byte[] withExif(byte[] jpeg, int orientation) {
        ByteBuffer segment = ByteBuffer.allocate(36);
        segment.putShort((short) 0xFFE1).putShort((short) 34).put("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        segment.put((byte) 'M').put((byte) 'M').putShort((short) 42).putInt(8);
        segment.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1)
                .putShort((short) orientation).putShort((short) 0).putInt(0);
        return ByteBuffer.allocate(jpeg.length + 36).put(jpeg, 0, 2).put(segment.array())
                .put(jpeg, 2, jpeg.length - 2).array();
    }

    private static byte[] hugePngHeader() {
        ByteBuffer header = ByteBuffer.allocate(17).put("IHDR".getBytes(StandardCharsets.US_ASCII))
                .putInt(30_000).putInt(30_000).put(new byte[]{8, 2, 0, 0, 0});
        CRC32 crc = new CRC32();
        crc.update(header.array());
        return ByteBuffer.allocate(33).put(new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'})
                .putInt(13).put(header.array()).putInt((int) crc.getValue()).array();
    }

    private record Account(String id, String token, String email) {}

    private Account account(boolean administrator) {
        String email = "support-" + UUID.randomUUID() + "@test.com";
        var registration = new InsertUpdateUserDTO();
        registration.setUsername("Teste de suporte");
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
        return new Account(id, token, email);
    }

    private RequestSpecification request(Account account) {
        return given().header("Authorization", "Bearer " + account.token()).contentType(ContentType.JSON);
    }
}
