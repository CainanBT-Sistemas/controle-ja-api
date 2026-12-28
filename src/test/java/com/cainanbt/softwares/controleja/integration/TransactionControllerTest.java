package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.AccountDTO;
import com.cainanbt.softwares.controleja.dtos.CategoryDTO;
import com.cainanbt.softwares.controleja.dtos.CreditCardDTO;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.TransactionDTO;
import com.cainanbt.softwares.controleja.dtos.TransactionItemDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.dtos.invoices.InvoicePaymentRequestDTO;
import com.cainanbt.softwares.controleja.dtos.responses.AccountResponseDTO;
import com.cainanbt.softwares.controleja.dtos.responses.CategoryResponseDTO;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.enums.RecurrenceFrequency;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.services.AccountActionEmailSender;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.workers.RecurrenceWorkerService;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TransactionControllerTest extends BaseTest {

    @MockitoBean
    private AccountActionEmailSender accountActionEmailSender;

    @Autowired
    private RecurrenceWorkerService workerService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private DataSource dataSource;

    private String token;
    private UUID userId;
    private UUID walletId;
    private UUID bankId;
    private UUID categoryId;

    @Test
    void paginatesStatementWithStableTiesAndGlobalSummary() {
        long date = DateUtils.localDateToEpoch(LocalDate.of(2025, 6, 10));
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000003");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID third = UUID.fromString("00000000-0000-0000-0000-000000000001");
        insertStatementRow(first, date, "DESPESA", "café 100%", walletId, null, null);
        insertStatementRow(second, date, "RECEITA", "CAFÉ 100%", walletId, null, null);
        insertStatementRow(third, date, "DESPESA", "café 100x", walletId, null, null);

        String cursor = given().header("Authorization", "Bearer " + token)
                .queryParam("start", date).queryParam("end", date)
                .queryParam("q", "CAFÉ 100%").queryParam("limit", 1)
                .get("/transactions/page").then().statusCode(200)
                .body("items[0].id", is(first.toString()))
                .body("summary.totalIncome", is(10.0f))
                .body("summary.totalExpense", is(10.0f))
                .body("summary.balance", is(0.0f))
                .extract().path("nextCursor");

        String otherEmail = "statement_" + UUID.randomUUID() + "@test.com";
        InsertUpdateUserDTO otherUser = new InsertUpdateUserDTO();
        otherUser.setUsername("Outro usuário");
        otherUser.setEmail(otherEmail);
        otherUser.setPassword("123456");
        given().contentType(ContentType.JSON).body(otherUser).post("/users/register").then().statusCode(200);
        verifyEmail(otherEmail);
        UserLoginDTO otherLogin = UserLoginDTO.builder().email(otherEmail).password("123456").build();
        String otherToken = given().contentType(ContentType.JSON).body(otherLogin).post("/auth")
                .then().statusCode(200).extract().path("tokens.accessToken");
        given().header("Authorization", "Bearer " + otherToken)
                .queryParam("start", date).queryParam("end", date).queryParam("q", "CAFÉ 100%")
                .queryParam("cursor", cursor).get("/transactions/page").then().statusCode(400);
        given().header("Authorization", "Bearer " + otherToken)
                .queryParam("start", date).queryParam("end", date)
                .get("/transactions/page").then().statusCode(200).body("items", hasSize(0));

        UUID newer = UUID.fromString("00000000-0000-0000-0000-000000000004");
        insertStatementRow(newer, date, "DESPESA", "café 100%", walletId, null, null);

        given().header("Authorization", "Bearer " + token)
                .queryParam("start", date).queryParam("end", date)
                .queryParam("q", "café 100%").queryParam("limit", 1).queryParam("cursor", cursor)
                .get("/transactions/page").then().statusCode(200)
                .body("items[0].id", is(second.toString()))
                .body("nextCursor", nullValue()).body("summary", nullValue());

        given().header("Authorization", "Bearer " + token)
                .queryParam("start", date).queryParam("end", date)
                .queryParam("q", "different").queryParam("cursor", cursor)
                .get("/transactions/page").then().statusCode(400);
    }

    @Test
    void resolvesTransferCounterpartOutsideThePageAndFiltersByBothAccounts() {
        long date = DateUtils.localDateToEpoch(LocalDate.of(2025, 6, 10));
        UUID outgoing = UUID.randomUUID();
        UUID incoming = UUID.randomUUID();
        insertStatementRow(outgoing, date, "TRANSFERENCIA_SAIDA", "envio", walletId, null, null);
        insertStatementRow(incoming, date + 1, "TRANSFERENCIA_ENTRADA", "envio", bankId, outgoing, null);
        UUID deleted = UUID.randomUUID();
        insertStatementRow(deleted, date, "TRANSFERENCIA_ENTRADA", "excluída", bankId, outgoing, date);

        given().header("Authorization", "Bearer " + token)
                .queryParam("start", date).queryParam("end", date).queryParam("accountIds", bankId)
                .get("/transactions/page").then().statusCode(200).body("items", hasSize(1))
                .body("items[0].id", is(outgoing.toString()))
                .body("summary.totalExpense", is(10.0f));

        given().header("Authorization", "Bearer " + token)
                .get("/transactions/" + outgoing + "/counterpart").then().statusCode(200)
                .body("id", is(incoming.toString())).body("accountId", is(bankId.toString()));

        given().header("Authorization", "Bearer " + token)
                .get("/transactions/" + incoming + "/counterpart").then().statusCode(200)
                .body("id", is(outgoing.toString()));

        given().header("Authorization", "Bearer " + token)
                .get("/transactions/" + deleted + "/counterpart").then().statusCode(404);
    }

    @Test
    void paginatesInvoicesAndTransactionsInOneOrder() {
        long savedDueDate = DateUtils.localDateToEpoch(LocalDate.of(2025, 6, 15));
        long effectiveDueDate = DateUtils.localDateToEpoch(LocalDate.of(2025, 6, 16));
        UUID cardAccount = createCreditCardAux("Cartão da página", new BigDecimal("1000"));
        UUID card = jdbcTemplate.queryForObject("SELECT id FROM credit_cards WHERE account_id = ?",
                UUID.class, cardAccount);
        UUID invoice = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO invoicess (id, user_id, credit_card_id, month, year, expiration_date,
                    created_at, amount, enabled, paid)
                VALUES (?, ?, ?, 6, 2025, ?, 1, 25, true, false),
                       (?, ?, ?, 7, 2025, ?, 1, 0, true, false)
                """, invoice, userId, card, savedDueDate, UUID.randomUUID(), userId, card, savedDueDate);
        UUID cashExpense = UUID.randomUUID();
        insertStatementRow(cashExpense, effectiveDueDate, "DESPESA", "débito", walletId, null, null);
        insertStatementRow(UUID.randomUUID(), effectiveDueDate, "DESPESA", "compra no cartão",
                cardAccount, null, null);
        UUID excludedIncome = UUID.randomUUID();
        insertStatementRow(excludedIncome, effectiveDueDate, "RECEITA", "receita controlada", walletId, null, null);
        jdbcTemplate.update("UPDATE transactions SET track_item_receipts = true WHERE id = ?", excludedIncome);
        UUID payment = UUID.randomUUID();
        insertStatementRow(payment, savedDueDate, "PAGAMENTO_FATURA", "pagamento", walletId, null, null);

        var legacy = given().header("Authorization", "Bearer " + token)
                .queryParam("start", savedDueDate).queryParam("end", effectiveDueDate)
                .get("/transactions").then().statusCode(200).extract().jsonPath();
        assertEquals(4, legacy.getList("id").size());
        assertTrue(legacy.getList("id").contains(invoice.toString()));

        UUID otherCategory = UUID.randomUUID();
        String cursor = given().header("Authorization", "Bearer " + token)
                .queryParam("start", savedDueDate).queryParam("end", effectiveDueDate)
                .queryParam("type", "DESPESA").queryParam("categoryIds", categoryId + "," + otherCategory)
                .queryParam("limit", 1)
                .get("/transactions/page").then().statusCode(200)
                .body("items[0].id", is(cashExpense.toString())).body("summary.totalExpense", is(35.0f))
                .extract().path("nextCursor");
        assertTrue(cursor != null && !cursor.isBlank());

        given().header("Authorization", "Bearer " + token)
                .queryParam("start", savedDueDate).queryParam("end", effectiveDueDate)
                .queryParam("type", "DESPESA").queryParam("categoryIds", otherCategory + "," + categoryId)
                .queryParam("limit", 1).queryParam("cursor", cursor)
                .get("/transactions/page").then().statusCode(200)
                .body("items[0].id", is(invoice.toString())).body("nextCursor", nullValue());

        given().header("Authorization", "Bearer " + token)
                .queryParam("start", savedDueDate).queryParam("end", savedDueDate)
                .queryParam("q", "CARTÃO DA PÁGINA - JUNHO").queryParam("type", "DESPESA")
                .queryParam("categoryIds", UUID.randomUUID()).queryParam("accountIds", cardAccount)
                .get("/transactions/page").then().statusCode(200).body("items", hasSize(1))
                .body("items[0].id", is(invoice.toString()))
                .body("items[0].date", is(effectiveDueDate)).body("items[0].categoryId", nullValue())
                .body("items[0].categoryName", is("Fatura de Cartão"))
                .body("summary.totalExpense", is(25.0f)).body("nextCursor", nullValue());

        given().header("Authorization", "Bearer " + token)
                .queryParam("start", savedDueDate).queryParam("end", effectiveDueDate)
                .get("/transactions/page").then().statusCode(200).body("items", hasSize(4))
                .body("summary.totalIncome", is(0)).body("summary.totalExpense", is(45.0f));
    }

    @Test
    void rejectsInvalidPageArgumentsAndUnauthenticatedAccess() {
        given().queryParam("start", 1).queryParam("end", 2)
                .get("/transactions/page").then().statusCode(401);
        given().header("Authorization", "Bearer " + token)
                .queryParam("start", 2).queryParam("end", 1)
                .get("/transactions/page").then().statusCode(400);
        given().header("Authorization", "Bearer " + token)
                .queryParam("start", 1).queryParam("end", 2).queryParam("limit", 101)
                .get("/transactions/page").then().statusCode(400);
        given().header("Authorization", "Bearer " + token)
                .queryParam("start", 1).queryParam("end", 2).queryParam("cursor", "invalid")
                .get("/transactions/page").then().statusCode(400);
    }


    private void insertStatementRow(UUID id, long date, String type, String name, UUID account,
                                    UUID parent, Long deletedAt) {
        jdbcTemplate.update("""
                INSERT INTO transactions (id, user_id, account_id, category_id, name, type, amount,
                    date, created_at, enabled, fixed, paid, parent_transaction_id, deleted_at,
                    track_item_receipts, item_receipts_closed, item_receipts_applied_amount)
                VALUES (?, ?, ?, ?, ?, ?, 10, ?, 1, true, false, false, ?, ?, false, false, 0)
                """, id, userId, account, categoryId, name, type, date, parent, deletedAt);
    }


    @BeforeEach
    void setupUserAndData() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String email = "trans_" + unique + "@test.com";
        InsertUpdateUserDTO user = new InsertUpdateUserDTO();
        user.setUsername("Tester " + unique);
        user.setEmail(email);
        user.setPassword("123456");
        userId = UUID.fromString(given().contentType(ContentType.JSON).body(user).post("/users/register")
                .then().statusCode(200)
                .extract().path("id"));
        verifyEmail(email);
        jdbcTemplate.update("UPDATE users SET plan = 'PLUS' WHERE id = ?", userId);

        UserLoginDTO login = UserLoginDTO.builder().email(email).password("123456").build();
        token = given().contentType(ContentType.JSON).body(login).post("/auth").then().extract().path("tokens.accessToken");

        CategoryDTO cat = new CategoryDTO();
        cat.setName("Geral");
        cat.setCategoryType("DESPESA");
        categoryId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(cat).post("/categories")
                .then().statusCode(200).extract().as(CategoryResponseDTO.class).getId();

        AccountDTO acc1 = new AccountDTO();
        acc1.setName("Carteira Teste " + unique);
        acc1.setType(AccountType.WALLET);
        acc1.setInitialBalance(new BigDecimal("1000.00"));
        walletId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(acc1).post("/accounts")
                .then().statusCode(200).extract().as(AccountResponseDTO.class).getId();

        AccountDTO acc2 = new AccountDTO();
        acc2.setName("Conta Itau " + unique);
        acc2.setType(AccountType.BANK);
        acc2.setInitialBalance(new BigDecimal("0.00"));
        bankId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(acc2).post("/accounts")
                .then().statusCode(200).extract().as(AccountResponseDTO.class).getId();
    }

    @Test
    void shouldPersistCompositionAndRestoreTheOriginalPendingState() {
        long dueDate = DateUtils.localDateToEpoch(LocalDate.of(2026, 12, 3));
        long paymentDate = DateUtils.localDateToEpoch(LocalDate.of(2026, 12, 8));
        TransactionDTO expense = new TransactionDTO();
        expense.setName("Compra detalhada");
        expense.setDescription("Conferir cupom\nCompra da semana");
        expense.setType(TransactionType.DESPESA);
        expense.setAccountId(walletId);
        expense.setCategoryId(categoryId);
        expense.setDate(dueDate);
        expense.setPaid(false);
        expense.setIsFixed(false);
        expense.setAmount(new BigDecimal("100.00"));
        expense.setItems(List.of(new TransactionItemDTO("Arroz", new BigDecimal("35.50"))));
        String id = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(expense).post("/transactions")
                .then().statusCode(200).extract().path("id");

        expense.setItems(null);
        expense.setOriginalAmount(new BigDecimal("100.00"));
        expense.setInterestAmount(new BigDecimal("8.00"));
        expense.setFineAmount(new BigDecimal("4.00"));
        expense.setDiscountAmount(new BigDecimal("2.00"));
        expense.setPaid(true);
        expense.setDate(paymentDate);
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(expense).put("/transactions/" + id)
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token).get("/transactions/" + id)
                .then().statusCode(200).body("amount", is(110.0f))
                .body("originalAmount", is(100.0f)).body("fineAmount", is(4.0f))
                .body("items[0].name", is("Arroz"))
                .body("description", is("Conferir cupom\nCompra da semana"));
        assertEquals(new BigDecimal("890.00"), accountBalance(walletId));

        expense.setOriginalAmount(null);
        expense.setInterestAmount(null);
        expense.setFineAmount(null);
        expense.setDiscountAmount(null);
        expense.setPaid(false);
        expense.setAmount(new BigDecimal("110.00"));
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(expense).put("/transactions/" + id)
                .then().statusCode(200).body("amount", is(100.0f)).body("paid", is(false))
                .body("date", is(dueDate)).body("items[0].name", is("Arroz"));
        assertEquals(new BigDecimal("1000.00"), accountBalance(walletId));
    }

    @Test
    void shouldProtectTransactionAndCategoriesAcrossUsers() {
        String transactionId = createBankSingleExpense("Despesa privada", LocalDate.now(), false);

        String email = "other_" + UUID.randomUUID() + "@test.com";
        InsertUpdateUserDTO otherUser = new InsertUpdateUserDTO();
        otherUser.setUsername("Outro titular");
        otherUser.setEmail(email);
        otherUser.setPassword("123456");
        given().contentType(ContentType.JSON).body(otherUser).post("/users/register")
                .then().statusCode(200);
        verifyEmail(email);

        String otherToken = given().contentType(ContentType.JSON)
                .body(UserLoginDTO.builder().email(email).password("123456").build())
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");
        UUID otherAccountId = UUID.fromString(given().header("Authorization", "Bearer " + otherToken)
                .get("/accounts").then().statusCode(200).extract().path("[0].id"));

        given().header("Authorization", "Bearer " + otherToken)
                .get("/transactions/" + transactionId).then().statusCode(404);

        String outgoing = createTransfer("Transferência privada", BigDecimal.TEN);
        given().header("Authorization", "Bearer " + otherToken)
                .get("/transactions/" + outgoing + "/counterpart").then().statusCode(404);
        given().header("Authorization", "Bearer " + token)
                .get("/transactions/" + transactionId).then().statusCode(200)
                .body("name", is("Despesa privada"));

        TransactionDTO dto = new TransactionDTO();
        dto.setName("Despesa");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(BigDecimal.TEN);
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(false);
        dto.setAccountId(otherAccountId);
        dto.setCategoryId(categoryId);
        dto.setIsFixed(false);

        given().header("Authorization", "Bearer " + otherToken)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400);

        String defaultCategoryId = given().header("Authorization", "Bearer " + otherToken)
                .get("/categories").then().statusCode(200)
                .extract().path("find { it.isDefault && it.categoryType == 'DESPESA' }.id");
        dto.setCategoryId(UUID.fromString(defaultCategoryId));
        given().header("Authorization", "Bearer " + otherToken)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200).body("categoryId", is(defaultCategoryId));
    }

    @Test
    @DisplayName("CENÁRIO 1: Despesa e Receita (CRUD Básico)")
    void shouldCreateUpdateAndDeleteTransaction() {
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Almoço");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("50.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(true);
        dto.setAccountId(walletId);
        dto.setCategoryId(categoryId);
        dto.setIsFixed(false);

        String txId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("id", notNullValue())
                .extract().path("id");

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(950.0f));

        dto.setAmount(new BigDecimal("70.00"));
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).put("/transactions/" + txId)
                .then().statusCode(200)
                .body("amount", is(70.0f));

        // Listagem
        given().header("Authorization", "Bearer " + token)
                .param("start", DateUtils.getEpochNow() - 86400000L)
                .param("end", DateUtils.getEpochNow() + 86400000L)
                .get("/transactions")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token).delete("/transactions/" + txId)
                .then().statusCode(200);
    }

    @Test
    @DisplayName("CENÁRIO 2: Transferência entre Contas (Partidas Dobradas)")
    void shouldPerformTransferBetweenAccounts() {
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Enviando pro Banco");
        dto.setType(TransactionType.TRANSFERENCIA);
        dto.setAmount(new BigDecimal("200.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(true);
        dto.setAccountId(walletId); // Sai daqui
        dto.setTargetAccountId(bankId); // Entra aqui
        dto.setIsFixed(false);

        io.restassured.response.Response transferResponse = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200).body("parentTransactionId", nullValue())
                .extract().response();
        String transferOutId = transferResponse.path("id");
        String transferCategoryId = transferResponse.path("categoryId");
        org.junit.jupiter.api.Assertions.assertNotNull(transferCategoryId);
        assertEquals(
                "TRANSFERENCIA",
                jdbcTemplate.queryForObject(
                        "SELECT category_type FROM category WHERE id = ? AND is_default = true",
                        String.class,
                        UUID.fromString(transferCategoryId)
                )
        );

        // Valida saldos cruzados
        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(800.0f)); // 1000 - 200

        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(200.0f)); // 0 + 200

        given().header("Authorization", "Bearer " + token)
                .param("start", DateUtils.getEpochNow() - 86400000L)
                .param("end", DateUtils.getEpochNow() + 86400000L)
                .get("/transactions")
                .then().statusCode(200)
                .body("find { it.type == 'TRANSFERENCIA_SAIDA' }.id", is(transferOutId))
                .body("find { it.type == 'TRANSFERENCIA_SAIDA' }.categoryId", is(transferCategoryId))
                .body("find { it.type == 'TRANSFERENCIA_SAIDA' }.parentTransactionId", nullValue())
                .body("find { it.type == 'TRANSFERENCIA_ENTRADA' }.categoryId", is(transferCategoryId))
                .body("find { it.type == 'TRANSFERENCIA_ENTRADA' }.parentTransactionId", is(transferOutId));
    }

    @Test
    @DisplayName("Transferência resolve categoria técnica sem depender do payload")
    void shouldResolveTechnicalTransferCategoryWithoutPayloadCategory() {
        TransactionDTO dto = transferUpdateDto(
                "Transferência técnica",
                new BigDecimal("125.00"),
                walletId,
                bankId,
                true
        );

        String transferOutId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .extract().path("id");

        List<Map<String, Object>> transfers = listTransfersByName("Transferência técnica");
        Map<String, Object> out = findByType(transfers, "TRANSFERENCIA_SAIDA");
        Map<String, Object> in = findByType(transfers, "TRANSFERENCIA_ENTRADA");

        org.junit.jupiter.api.Assertions.assertNotNull(out.get("categoryId"));
        assertEquals(out.get("categoryId"), in.get("categoryId"));
        org.junit.jupiter.api.Assertions.assertEquals(transferOutId, in.get("parentTransactionId"));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(875.0f));
        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(125.0f));
    }

    @Test
    @DisplayName("Transferência recorrente preserva categoria técnica na regra e projeções")
    void shouldPreserveTechnicalCategoryInRecurringTransferProjections() {
        TransactionDTO dto = transferUpdateDto(
                "Transferência recorrente técnica",
                new BigDecimal("25.00"),
                walletId,
                bankId,
                false
        );
        dto.setIsFixed(true);
        dto.setRecurrenceFrequency(com.cainanbt.softwares.controleja.enums.RecurrenceFrequency.MONTHLY);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("categoryId", org.hamcrest.Matchers.notNullValue());

        Integer transferCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions t "
                        + "JOIN category c ON c.id = t.category_id "
                        + "WHERE t.name = ? "
                        + "AND t.type IN ('TRANSFERENCIA_SAIDA', 'TRANSFERENCIA_ENTRADA') "
                        + "AND c.category_type = 'TRANSFERENCIA' "
                        + "AND c.is_default = true",
                Integer.class,
                "Transferência recorrente técnica"
        );
        org.junit.jupiter.api.Assertions.assertTrue(transferCount != null && transferCount > 2);
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM recurrence_rules r "
                                + "JOIN category c ON c.id = r.category_id "
                                + "WHERE r.name = ? AND c.category_type = 'TRANSFERENCIA' "
                                + "AND c.is_default = true",
                        Integer.class,
                        "Transferência recorrente técnica"
                )
        );
    }

    @Test
    @DisplayName("Transferência sem categoria técnica retorna erro de domínio e não altera saldos")
    void shouldRejectTransferWhenTechnicalCategoryIsMissing() {
        assertEquals(
                "NO",
                jdbcTemplate.queryForObject(
                        "SELECT is_nullable FROM information_schema.columns "
                                + "WHERE table_schema = 'public' AND table_name = 'transactions' "
                                + "AND column_name = 'category_id'",
                        String.class
                )
        );
        jdbcTemplate.update(
                "UPDATE category SET deleted_at = ? "
                        + "WHERE category_type = 'TRANSFERENCIA' AND is_default = true AND user_id = ?",
                DateUtils.getEpochNow(),
                userId
        );

        TransactionDTO dto = transferUpdateDto(
                "Transferência sem categoria técnica",
                new BigDecimal("50.00"),
                walletId,
                bankId,
                true
        );

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400)
                .body("message", containsString("categoria tecnica de transferencia"));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(1000.0f));
        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(0.0f));
    }

    @Test
    @DisplayName("Transferência bloqueia origem igual ao destino sem depender de categoria")
    void shouldRejectTransferBetweenSameAccountWithoutCategory() {
        TransactionDTO dto = transferUpdateDto(
                "Transferência inválida",
                new BigDecimal("50.00"),
                walletId,
                walletId,
                true
        );

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400)
                .body("message", containsString("origem e destino devem ser diferentes"));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(1000.0f));
    }

    @Test
    @DisplayName("Despesa continua exigindo categoria")
    void shouldRejectExpenseWithoutCategory() {
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Despesa sem categoria");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("50.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(true);
        dto.setAccountId(walletId);
        dto.setIsFixed(false);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400)
                .body("message", containsString("Categoria não encontrada"));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(1000.0f));
    }

    @Test
    @DisplayName("CENÁRIO 2.0.1: Transferência para poupança deve ser permitida mesmo fora do cálculo de saldo")
    void shouldPerformTransferToSavingsAccountEvenWhenItDoesNotCalculateBalance() {
        UUID savingsId = createAccount("Poupança Inter", AccountType.SAVINGS, BigDecimal.ZERO, false);
        TransactionDTO dto = transferUpdateDto("Aplicação Poupança", new BigDecimal("1000.00"), bankId, savingsId, true);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("type", is("TRANSFERENCIA_SAIDA"))
                .body("accountId", is(bankId.toString()));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(-1000.0f));
        given().header("Authorization", "Bearer " + token).get("/accounts/" + savingsId)
                .then().body("currentBalance", is(1000.0f));
    }

    @Test
    @DisplayName("CENÁRIO 2.0.2: Transferência para investimento patrimonial deve ser recusada")
    void shouldRejectTransferToInvestmentAccount() {
        UUID patrimonyId = createAccount("Investimento Patrimonial", AccountType.INVESTMENT, BigDecimal.ZERO, false);
        TransactionDTO dto = transferUpdateDto("Aplicação Investimento", new BigDecimal("500.00"), bankId, patrimonyId, true);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400)
                .body("message", containsString("Transferencia permitida apenas entre Carteira, Conta Bancaria e Poupanca"));
    }

    @Test
    @DisplayName("CENÁRIO 2.1: Editar transferência pela saída atualiza os dois lados")
    void shouldUpdateTransferPairFromOutgoingTransaction() {
        String transferOutId = createTransfer("Reserva", new BigDecimal("200.00"));

        TransactionDTO update = transferUpdateDto("Reserva editada", new BigDecimal("300.00"), walletId, bankId, true);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + transferOutId)
                .then().statusCode(200)
                .body("id", is(transferOutId))
                .body("type", is("TRANSFERENCIA_SAIDA"))
                .body("amount", is(300.0f))
                .body("categoryId", org.hamcrest.Matchers.notNullValue())
                .body("parentTransactionId", nullValue());

        List<Map<String, Object>> transfers = listTransfersByName("Reserva editada");

        Map<String, Object> out = findByType(transfers, "TRANSFERENCIA_SAIDA");
        Map<String, Object> in = findByType(transfers, "TRANSFERENCIA_ENTRADA");

        org.junit.jupiter.api.Assertions.assertEquals(transferOutId, out.get("id"));
        org.junit.jupiter.api.Assertions.assertNotNull(out.get("categoryId"));
        assertEquals(out.get("categoryId"), in.get("categoryId"));
        org.junit.jupiter.api.Assertions.assertNull(out.get("parentTransactionId"));
        org.junit.jupiter.api.Assertions.assertEquals(transferOutId, in.get("parentTransactionId"));
        org.junit.jupiter.api.Assertions.assertEquals(300.0f, ((Number) out.get("amount")).floatValue());
        org.junit.jupiter.api.Assertions.assertEquals(300.0f, ((Number) in.get("amount")).floatValue());

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(700.0f));
        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(300.0f));
    }

    @Test
    @DisplayName("CENÁRIO 2.2: Editar transferência pela entrada encontra a saída e atualiza os dois lados")
    void shouldUpdateTransferPairFromIncomingTransaction() {
        String transferOutId = createTransfer("Aporte", new BigDecimal("200.00"));
        String transferInId = findIncomingIdForParent(transferOutId);

        TransactionDTO update = transferUpdateDto("Aporte editado", new BigDecimal("150.00"), walletId, bankId, false);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + transferInId)
                .then().statusCode(200)
                .body("id", is(transferOutId))
                .body("type", is("TRANSFERENCIA_SAIDA"))
                .body("amount", is(150.0f));

        List<Map<String, Object>> transfers = listTransfersByName("Aporte editado");
        Map<String, Object> out = findByType(transfers, "TRANSFERENCIA_SAIDA");
        Map<String, Object> in = findByType(transfers, "TRANSFERENCIA_ENTRADA");

        org.junit.jupiter.api.Assertions.assertEquals(Boolean.FALSE, out.get("paid"));
        org.junit.jupiter.api.Assertions.assertEquals(Boolean.FALSE, in.get("paid"));
        org.junit.jupiter.api.Assertions.assertEquals(transferOutId, in.get("parentTransactionId"));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(1000.0f));
        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(0.0f));
    }

    @Test
    @DisplayName("CENÁRIO 2.2.1: Inverter origem e destino atualiza os dois lados da transferência")
    void shouldSwapTransferOriginAndDestinationAccounts() {
        String transferOutId = createTransfer("Swap contas", new BigDecimal("200.00"));

        TransactionDTO update = transferUpdateDto("Swap contas", new BigDecimal("200.00"), bankId, walletId, true);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + transferOutId)
                .then().statusCode(200)
                .body("id", is(transferOutId))
                .body("type", is("TRANSFERENCIA_SAIDA"))
                .body("accountId", is(bankId.toString()))
                .body("parentTransactionId", nullValue());

        List<Map<String, Object>> transfers = listTransfersByName("Swap contas");
        Map<String, Object> out = findByType(transfers, "TRANSFERENCIA_SAIDA");
        Map<String, Object> in = findByType(transfers, "TRANSFERENCIA_ENTRADA");

        org.junit.jupiter.api.Assertions.assertEquals(bankId.toString(), out.get("accountId"));
        org.junit.jupiter.api.Assertions.assertEquals(walletId.toString(), in.get("accountId"));
        org.junit.jupiter.api.Assertions.assertEquals(transferOutId, in.get("parentTransactionId"));

        given().header("Authorization", "Bearer " + token).get("/accounts/" + walletId)
                .then().body("currentBalance", is(1200.0f));
        given().header("Authorization", "Bearer " + token).get("/accounts/" + bankId)
                .then().body("currentBalance", is(-200.0f));
    }

    @Test
    @DisplayName("CENÁRIO 2.3: Excluir transferência por qualquer lado remove o par")
    void shouldDeleteTransferPairFromEitherSide() {
        String firstTransferOutId = createTransfer("Excluir pela saída", new BigDecimal("100.00"));

        given().header("Authorization", "Bearer " + token)
                .delete("/transactions/" + firstTransferOutId)
                .then().statusCode(200);

        assertNoTransfersByName("Excluir pela saída");

        String secondTransferOutId = createTransfer("Excluir pela entrada", new BigDecimal("120.00"));
        String secondTransferInId = findIncomingIdForParent(secondTransferOutId);

        given().header("Authorization", "Bearer " + token)
                .delete("/transactions/" + secondTransferInId)
                .then().statusCode(200);

        assertNoTransfersByName("Excluir pela entrada");
    }

    @Test
    @DisplayName("Compra à vista aberta pode ser convertida em 10 parcelas sem nova baixa de limite")
    void shouldConvertOpenCashCreditCardPurchaseToTenInstallments() {
        String cardName = "Cartão Conversão " + System.nanoTime();
        UUID cardAccountId = createCreditCardAux(cardName, new BigDecimal("2000.00"));
        String cardId = given().header("Authorization", "Bearer " + token)
                .get("/cards")
                .then().statusCode(200)
                .extract().path("find { it.name == '" + cardName + "' }.id");

        TransactionDTO purchase = new TransactionDTO();
        purchase.setName("Notebook");
        purchase.setType(TransactionType.DESPESA);
        purchase.setAmount(new BigDecimal("1500.00"));
        purchase.setDate(DateUtils.getEpochNow());
        purchase.setPaid(false);
        purchase.setAccountId(cardAccountId);
        purchase.setCreditCardId(UUID.fromString(cardId));
        purchase.setCategoryId(categoryId);
        purchase.setInstallments(1);
        purchase.setIsFixed(false);

        String purchaseId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(purchase).post("/transactions")
                .then().statusCode(200)
                .extract().path("id");

        BigDecimal limitBefore = jdbcTemplate.queryForObject(
                "SELECT current_limit FROM credit_cards WHERE id = ?",
                BigDecimal.class,
                UUID.fromString(cardId)
        );

        purchase.setInstallments(10);
        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ALL")
                .contentType(ContentType.JSON).body(purchase)
                .put("/transactions/" + purchaseId)
                .then().statusCode(200)
                .body("id", is(purchaseId));

        assertEquals(
                10,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM installment_plan WHERE purchase_id = ? AND deleted_at IS NULL",
                        Integer.class,
                        UUID.fromString(purchaseId)
                )
        );
        assertEquals(
                new BigDecimal("1500.00"),
                jdbcTemplate.queryForObject(
                        "SELECT SUM(amount) FROM installment_plan WHERE purchase_id = ? AND deleted_at IS NULL",
                        BigDecimal.class,
                        UUID.fromString(purchaseId)
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM transactions WHERE id = ? AND deleted_at IS NULL",
                        Integer.class,
                        UUID.fromString(purchaseId)
                )
        );
        assertEquals(
                limitBefore,
                jdbcTemplate.queryForObject(
                        "SELECT current_limit FROM credit_cards WHERE id = ?",
                        BigDecimal.class,
                        UUID.fromString(cardId)
                )
        );
    }

    @Test
    @DisplayName("Adiantamento e desconto de outra compra na mesma fatura não bloqueiam conversão")
    void shouldConvertPurchaseWhenAnotherPurchaseInInvoiceWasAdvancedWithDiscount() {
        String cardName = "Cartão Conversão Isolada " + System.nanoTime();
        UUID cardAccountId = createCreditCardAux(cardName, new BigDecimal("3000.00"));
        UUID cardId = UUID.fromString(given().header("Authorization", "Bearer " + token)
                .get("/cards")
                .then().statusCode(200)
                .extract().path("find { it.name == '" + cardName + "' }.id"));

        TransactionDTO targetPurchase = new TransactionDTO();
        targetPurchase.setName("Compra para converter");
        targetPurchase.setType(TransactionType.DESPESA);
        targetPurchase.setAmount(new BigDecimal("300.00"));
        targetPurchase.setDate(DateUtils.getEpochNow());
        targetPurchase.setPaid(false);
        targetPurchase.setAccountId(cardAccountId);
        targetPurchase.setCreditCardId(cardId);
        targetPurchase.setCategoryId(categoryId);
        targetPurchase.setInstallments(1);
        targetPurchase.setIsFixed(false);

        UUID targetPurchaseId = UUID.fromString(given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(targetPurchase).post("/transactions")
                .then().statusCode(200)
                .extract().path("id"));

        TransactionDTO otherPurchase = new TransactionDTO();
        otherPurchase.setName("Outra compra adiantada");
        otherPurchase.setType(TransactionType.DESPESA);
        otherPurchase.setAmount(new BigDecimal("600.00"));
        otherPurchase.setDate(targetPurchase.getDate());
        otherPurchase.setPaid(false);
        otherPurchase.setAccountId(cardAccountId);
        otherPurchase.setCreditCardId(cardId);
        otherPurchase.setCategoryId(categoryId);
        otherPurchase.setInstallments(3);
        otherPurchase.setIsFixed(false);

        UUID otherPurchaseId = UUID.fromString(given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(otherPurchase).post("/transactions")
                .then().statusCode(200)
                .extract().path("id"));

        UUID currentInvoiceId = jdbcTemplate.queryForObject(
                "SELECT invoices_id FROM installment_plan "
                        + "WHERE purchase_id = ? AND current_installment = 1 AND deleted_at IS NULL",
                UUID.class,
                targetPurchaseId
        );

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON)
                .body(Map.of(
                        "purchaseId", otherPurchaseId,
                        "quantityToAdvance", 1,
                        "discountAmount", new BigDecimal("10.00")
                ))
                .post("/invoices/" + currentInvoiceId + "/advance")
                .then().statusCode(200);

        targetPurchase.setInstallments(3);
        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ALL")
                .contentType(ContentType.JSON).body(targetPurchase)
                .put("/transactions/" + targetPurchaseId)
                .then().statusCode(200)
                .body("id", is(targetPurchaseId.toString()));

        assertEquals(
                3,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM installment_plan "
                                + "WHERE purchase_id = ? AND type = 'DESPESA' AND deleted_at IS NULL",
                        Integer.class,
                        targetPurchaseId
                )
        );
        assertEquals(
                1,
                jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM installment_plan "
                                + "WHERE purchase_id = ? AND type = 'RECEITA' "
                                + "AND amount = -10.00 AND deleted_at IS NULL",
                        Integer.class,
                        otherPurchaseId
                )
        );
    }

    @Test
    @DisplayName("CENÁRIO 3: Compra Parcelada no Crédito e Pagamento de Fatura")
    void shouldCreateInstallmentsOnCreditCardAndPay() {
        UUID cardAccountId = createCreditCardAux("Nubank Gold", new BigDecimal("2000.00"));

        TransactionDTO dto = new TransactionDTO();
        dto.setName("TV Smart");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("900.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(false);
        dto.setAccountId(cardAccountId);
        dto.setCategoryId(categoryId);
        dto.setInstallments(3);
        dto.setIsFixed(false);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token).get("/cards")
                .then().body("find { it.name == 'Nubank Gold' }.currentLimit", is(1100.0f));

        TransactionDTO pagamento = new TransactionDTO();
        pagamento.setName("Pagamento Fatura");
        pagamento.setType(TransactionType.PAGAMENTO_FATURA);
        pagamento.setAmount(new BigDecimal("300.00"));
        pagamento.setDate(DateUtils.getEpochNow());
        pagamento.setPaid(true);
        pagamento.setAccountId(walletId);
        pagamento.setTargetAccountId(cardAccountId);
        pagamento.setCategoryId(categoryId);
        pagamento.setIsFixed(false);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(pagamento).post("/transactions")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token).get("/cards")
                .then().body("find { it.name == 'Nubank Gold' }.currentLimit", is(1400.0f));
    }

    @Test
    void shouldKeepInvoiceChargesSeparateAndReverseOnlyTheirPayment() {
        UUID cardAccount = createCreditCardAux("Cartão com encargos", new BigDecimal("2000.00"));
        UUID invoice = createInvoiceForPayment(cardAccount, LocalDate.of(2025, 1, 1));

        InvoicePaymentRequestDTO request = new InvoicePaymentRequestDTO();
        request.setAccountId(walletId);
        request.setAmount(new BigDecimal("60.00"));
        request.setInterestAmount(new BigDecimal("9.00"));
        request.setFineAmount(new BigDecimal("3.00"));
        request.setSurchargeAmount(new BigDecimal("6.00"));
        request.setDiscountAmount(new BigDecimal("19.00"));
        request.setPaymentDate(DateUtils.localDateToEpoch(LocalDate.of(2025, 3, 1)));

        String paymentItemId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(request)
                .post("/invoices/" + invoice + "/payments")
                .then().statusCode(200)
                .body("totalAmount", is(99.0f)).body("paidAmount", is(59.0f)).body("openAmount", is(40.0f))
                .body("interestAmount", is(9.0f)).body("fineAmount", is(3.0f))
                .body("surchargeAmount", is(6.0f)).body("discountAmount", is(19.0f))
                .body("items.find { it.itemKind == 'INVOICE_INTEREST' }.amount", is(9.0f))
                .body("items.find { it.itemKind == 'INVOICE_FINE' }.amount", is(3.0f))
                .body("items.find { it.itemKind == 'INVOICE_SURCHARGE' }.amount", is(6.0f))
                .body("items.find { it.itemKind == 'INVOICE_DISCOUNT' }.amount", is(-19.0f))
                .body("items.find { it.itemKind == 'PURCHASE' }.amount", is(100.0f))
                .extract().path("items.find { it.itemKind == 'PAYMENT' }.id");
        assertEquals(new BigDecimal("941.00"), accountBalance(walletId));
        assertEquals(new BigDecimal("60.00"), accountBalance(cardAccount));
        assertEquals(new BigDecimal("1960.00"), invoiceCardLimit(invoice));

        UUID paymentId = jdbcTemplate.queryForObject(
                "SELECT transaction_id FROM invoicess WHERE id = ?", UUID.class, invoice);
        given().header("Authorization", "Bearer " + token)
                .get("/transactions/" + paymentId).then().statusCode(200)
                .body("amount", is(59.0f)).body("originalAmount", is(60.0f))
                .body("interestAmount", is(9.0f)).body("fineAmount", is(3.0f))
                .body("surchargeAmount", is(6.0f)).body("discountAmount", is(19.0f));
        given().header("Authorization", "Bearer " + token)
                .queryParam("start", request.getPaymentDate()).queryParam("end", request.getPaymentDate() + 86400000L)
                .get("/dashboard/summary").then().statusCode(200).body("totalExpense", is(-1.0f));

        given().header("Authorization", "Bearer " + token)
                .post("/invoices/payments/" + paymentItemId + "/cancel").then().statusCode(200)
                .body("openAmount", is(100.0f)).body("items", hasSize(1));
        given().header("Authorization", "Bearer " + token)
                .post("/invoices/payments/" + paymentId + "/cancel").then().statusCode(400);
        assertEquals(new BigDecimal("1000.00"), accountBalance(walletId));
        assertEquals(new BigDecimal("0.00"), accountBalance(cardAccount));
        assertEquals(new BigDecimal("1900.00"), invoiceCardLimit(invoice));

        request.setAmount(new BigDecimal("100.00"));
        request.setDiscountAmount(new BigDecimal("119.00"));
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(request).post("/invoices/" + invoice + "/payments")
                .then().statusCode(400);
        assertEquals(new BigDecimal("1000.00"), accountBalance(walletId));

        request.setDiscountAmount(new BigDecimal("118.00"));
        String fullPaymentItemId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(request).post("/invoices/" + invoice + "/payments")
                .then().statusCode(200).body("openAmount", is(0.0f))
                .extract().path("items.find { it.itemKind == 'PAYMENT' }.id");
        assertEquals(new BigDecimal("1000.00"), accountBalance(walletId));
        assertEquals(new BigDecimal("2000.00"), invoiceCardLimit(invoice));

        given().header("Authorization", "Bearer " + token)
                .post("/invoices/payments/" + fullPaymentItemId + "/cancel").then().statusCode(200)
                .body("openAmount", is(100.0f)).body("items.find { it.itemKind == 'PURCHASE' }.paid", is(false));
        float expenseAfterCancellation = given().header("Authorization", "Bearer " + token)
                .queryParam("start", request.getPaymentDate()).queryParam("end", request.getPaymentDate() + 86400000L)
                .get("/dashboard/summary").then().statusCode(200).extract().jsonPath().getFloat("totalExpense");
        assertEquals(0f, expenseAfterCancellation);
    }

    @Test
    void shouldRejectConcurrentPaymentsThatExceedInvoiceBalance() throws Exception {
        UUID cardAccount = createCreditCardAux("Cartão concorrente", new BigDecimal("2000.00"));
        UUID invoice = createInvoiceForPayment(cardAccount, LocalDate.of(2025, 1, 1));

        assertEquals(List.of(200, 400), runConcurrentInvoiceOperations(
                () -> payInvoice(invoice), () -> payInvoice(invoice)));

        assertEquals(new BigDecimal("30.00"), invoiceAmount(invoice));
        assertEquals(new BigDecimal("930.00"), accountBalance(walletId));
        assertEquals(new BigDecimal("70.00"), accountBalance(cardAccount));
        assertEquals(new BigDecimal("1970.00"), invoiceCardLimit(invoice));
        assertEquals(1, activeInvoicePayments(invoice));
    }

    @Test
    void shouldKeepBothPaymentsAcrossInvoicesSharingAccountAndCard() throws Exception {
        UUID cardAccount = createCreditCardAux("Cartão compartilhado", new BigDecimal("2000.00"));
        UUID january = createInvoiceForPayment(cardAccount, LocalDate.of(2025, 1, 1));
        UUID february = createInvoiceForPayment(cardAccount, LocalDate.of(2025, 2, 1));

        assertEquals(List.of(200, 200), runConcurrentInvoiceOperations(
                () -> payInvoice(january), () -> payInvoice(february)));

        assertEquals(new BigDecimal("30.00"), invoiceAmount(january));
        assertEquals(new BigDecimal("30.00"), invoiceAmount(february));
        assertEquals(new BigDecimal("860.00"), accountBalance(walletId));
        assertEquals(new BigDecimal("140.00"), accountBalance(cardAccount));
        assertEquals(new BigDecimal("1940.00"), invoiceCardLimit(january));
    }

    @Test
    void shouldReverseAnInvoicePaymentOnlyOnce() throws Exception {
        UUID cardAccount = createCreditCardAux("Cartão para cancelar", new BigDecimal("2000.00"));
        UUID invoice = createInvoiceForPayment(cardAccount, LocalDate.of(2025, 1, 1));
        assertEquals(200, payInvoice(invoice));
        UUID payment = jdbcTemplate.queryForObject(
                "SELECT transaction_id FROM invoicess WHERE id = ?", UUID.class, invoice);
        UUID paymentIn = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ?", UUID.class, payment);
        given().header("Authorization", "Bearer " + token)
                .delete("/transactions/" + paymentIn).then().statusCode(400);

        Callable<Integer> cancel = () -> given().header("Authorization", "Bearer " + token)
                .post("/invoices/payments/" + payment + "/cancel").statusCode();

        assertEquals(List.of(200, 400), runConcurrentInvoiceOperations(cancel, cancel));

        assertEquals(new BigDecimal("100.00"), invoiceAmount(invoice));
        assertEquals(new BigDecimal("1000.00"), accountBalance(walletId));
        assertEquals(new BigDecimal("0.00"), accountBalance(cardAccount));
        assertEquals(new BigDecimal("1900.00"), invoiceCardLimit(invoice));
        assertEquals(0, activeInvoicePayments(invoice));
    }

    @Test
    void shouldAccept420InstallmentsAndReject421OnCreateAndUpdate() {
        LocalDate date = LocalDate.of(2026, 1, 25);
        String transactionId = createBankInstallmentPurchase("No limite de parcelas", date, 420, false);
        TransactionDTO dto = bankInstallmentUpdate("Acima do limite de parcelas", date);
        dto.setInstallments(421);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400).body("message", is("O número máximo de parcelas é 420"));

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).put("/transactions/" + transactionId)
                .then().statusCode(400).body("message", is("O número máximo de parcelas é 420"));
    }

    @Test
    @DisplayName("CENÁRIO 4: Efeito Cascata (Update) e Cancelamento (Delete) de Assinatura")
    void shouldCascadeUpdateAndDeleteFixedTransaction() {
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Spotify Premium");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("20.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(true);
        dto.setAccountId(walletId);
        dto.setCategoryId(categoryId);
        dto.setIsFixed(true);
        dto.setRecurrenceFrequency(RecurrenceFrequency.MONTHLY);

        String txId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("id", notNullValue())
                .extract().path("id");

        workerService.processProjections();

        long start = DateUtils.getEpochNow() - 86400000L;
        long end = DateUtils.getEpochNow() + (366L * 86400000L); // +1 ano

        given().header("Authorization", "Bearer " + token)
                .param("start", start).param("end", end)
                .get("/transactions")
                .then().statusCode(200)
                .body("findAll { it.name == 'Spotify Premium' }", hasSize(greaterThanOrEqualTo(12)));

        dto.setAmount(new BigDecimal("25.00"));
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto)
                .put("/transactions/" + txId + "?operationScope=FROM_THIS_FORWARD")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .param("start", start).param("end", end)
                .get("/transactions")
                .then().statusCode(200)
                .body("findAll { it.name == 'Spotify Premium' && it.amount == 25.0f }", hasSize(greaterThanOrEqualTo(12)));

        given().header("Authorization", "Bearer " + token)
                .delete("/transactions/" + txId + "?operationScope=FROM_THIS_FORWARD")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .param("start", start).param("end", end)
                .get("/transactions")
                .then().statusCode(200)
                .body("findAll { it.name == 'Spotify Premium' }", hasSize(0));
    }

    @Test
    @DisplayName("CENÁRIO 5: Financiamento/Carnê (Geração Imediata e Exclusão em Cascata)")
    void shouldCreateAndCascadeDeleteInstallmentsForBank() {
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Financiamento Moto");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("1000.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(true); // Paga a primeira
        dto.setAccountId(bankId);
        dto.setCategoryId(categoryId);
        dto.setIsFixed(false);
        dto.setInstallments(3);

        String primeiraParcelaId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("amount", is(333.34f))
                .extract().path("id");

        long start = DateUtils.getEpochNow() - 86400000L;
        long end = DateUtils.getEpochNow() + (100L * 86400000L); // +3 meses

        given().header("Authorization", "Bearer " + token)
                .param("start", start).param("end", end)
                .get("/transactions")
                .then().statusCode(200)
                .body("findAll { it.name.contains('Financiamento Moto') }", hasSize(3));

        given().header("Authorization", "Bearer " + token)
                .delete("/transactions/" + primeiraParcelaId + "?operationScope=FROM_THIS_FORWARD")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .param("start", start).param("end", end)
                .get("/transactions")
                .then().statusCode(200)
                .body("findAll { it.name.contains('Financiamento Moto') }", hasSize(0));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão exclui somente a parcela selecionada")
    void shouldDeleteOnlySelectedBankInstallment() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Delete Uma", LocalDate.of(2026, 1, 25), 3, false);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .delete("/transactions/" + secondId)
                .then().statusCode(200);

        assertActiveInstallmentNames(firstId,
                "Despesa Parcelada Delete Uma (1/3)",
                "Despesa Parcelada Delete Uma (3/3)");
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão exclui da parcela selecionada em diante")
    void shouldDeleteBankInstallmentsFromThisForward() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Delete Frente", LocalDate.of(2026, 1, 25), 4, false);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .delete("/transactions/" + secondId)
                .then().statusCode(200);

        assertActiveInstallmentNames(firstId, "Despesa Parcelada Delete Frente (1/4)");
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão retorna metadados confiáveis da série")
    void shouldReturnBankInstallmentSeriesMetadata() {
        String firstId = createBankInstallmentPurchase(
                "Compra 200 em 10x",
                LocalDate.of(2026, 1, 25),
                10,
                false,
                TransactionType.DESPESA,
                categoryId,
                new BigDecimal("200.00")
        );
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );
        jdbcTemplate.update("UPDATE transactions SET paid = true WHERE id = ?", UUID.fromString(firstId));

        given().header("Authorization", "Bearer " + token)
                .get("/transactions/" + secondId)
                .then().statusCode(200)
                .body("installmentSeriesId", is(firstId))
                .body("currentInstallment", is(2))
                .body("totalInstallmentsPlan", is(10))
                .body("amount", is(20.0F))
                .body("installmentSeriesTotalAmount", is(200.0F))
                .body("paidInstallments", is(1));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão preserva total original da numeração após exclusão parcial")
    void shouldKeepOriginalInstallmentTotalWhenUpdatingAfterPartialDelete() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Numeracao", LocalDate.of(2026, 1, 25), 3, false);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .delete("/transactions/" + secondId)
                .then().statusCode(200);

        TransactionDTO update = bankInstallmentUpdate("Despesa Parcelada Numeracao (3/3)", LocalDate.of(2026, 3, 30), new BigDecimal("250.00"));
        String thirdId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? AND deleted_at IS NULL ORDER BY date DESC LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + thirdId)
                .then().statusCode(200)
                .body("currentInstallment", is(3))
                .body("totalInstallmentsPlan", is(3));

        assertActiveInstallmentNames(firstId,
                "Despesa Parcelada Numeracao (1/3)",
                "Despesa Parcelada Numeracao (3/3)");
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão aplica nova data deste lançamento em diante")
    void shouldUpdateBankInstallmentDatesFromThisForward() {
        String firstId = createBankInstallmentPurchase("Curso", LocalDate.of(2026, 1, 25), 6, false);

        TransactionDTO update = bankInstallmentUpdate("Curso", LocalDate.of(2026, 1, 30), new BigDecimal("100.00"));
        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + firstId)
                .then().statusCode(200)
                .body("currentInstallment", is(1))
                .body("totalInstallmentsPlan", is(6));

        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 30),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 30),
                LocalDate.of(2026, 4, 30),
                LocalDate.of(2026, 5, 30),
                LocalDate.of(2026, 6, 30));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão com ONLY_THIS muda apenas a parcela selecionada")
    void shouldUpdateOnlySelectedBankInstallmentDate() {
        String firstId = createBankInstallmentPurchase("Seguro", LocalDate.of(2026, 1, 25), 3, false);

        TransactionDTO update = bankInstallmentUpdate("Seguro", LocalDate.of(2026, 1, 30));
        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + firstId)
                .then().statusCode(200)
                .body("currentInstallment", is(1))
                .body("totalInstallmentsPlan", is(3));

        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 30),
                LocalDate.of(2026, 2, 25),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão rejeita ALL")
    void shouldRejectAllScopeForBankInstallments() {
        String firstId = createBankInstallmentPurchase("Material", LocalDate.of(2026, 1, 25), 3, false);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO update = bankInstallmentUpdate("Material", LocalDate.of(2026, 2, 28));
        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ALL")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + secondId)
                .then().statusCode(400)
                .body("message", containsString("todas as parcelas comuns"));

        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 25),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Despesa à vista fora do cartão rejeita conversão para parcelada")
    void shouldRejectChangingSingleBankExpenseToInstallment() {
        String txId = createBankSingleExpense("Despesa À Vista", LocalDate.of(2026, 1, 25), false);

        TransactionDTO update = bankInstallmentUpdate("Despesa À Vista", LocalDate.of(2026, 1, 25), new BigDecimal("300.00"));
        update.setInstallments(3);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + txId)
                .then().statusCode(400)
                .body("message", containsString("condição do lançamento não pode ser alterada"));

        Integer children = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transactions WHERE parent_transaction_id = ?",
                Integer.class,
                UUID.fromString(txId)
        );
        assertEquals(0, children);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão rejeita conversão para fixa")
    void shouldRejectChangingBankInstallmentToFixed() {
        String firstId = createBankInstallmentPurchase("Parcelada Não Vira Fixa", LocalDate.of(2026, 1, 25), 3, false);

        TransactionDTO update = bankInstallmentUpdate("Parcelada Não Vira Fixa", LocalDate.of(2026, 1, 25), new BigDecimal("200.00"));
        update.setIsFixed(true);
        update.setRecurrenceFrequency(RecurrenceFrequency.MONTHLY);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + firstId)
                .then().statusCode(400)
                .body("message", containsString("condição do lançamento não pode ser alterada"));

        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 25),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Despesa fixa fora do cartão rejeita conversão para à vista")
    void shouldRejectChangingFixedBankExpenseToSingle() {
        String txId = createBankFixedExpense("Despesa Fixa", LocalDate.of(2026, 1, 25));

        TransactionDTO update = bankInstallmentUpdate("Despesa Fixa", LocalDate.of(2026, 1, 25), new BigDecimal("100.00"));
        update.setInstallments(1);
        update.setIsFixed(false);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + txId)
                .then().statusCode(400)
                .body("message", containsString("condição do lançamento não pode ser alterada"));

        Boolean fixed = jdbcTemplate.queryForObject(
                "SELECT fixed FROM transactions WHERE id = ?",
                Boolean.class,
                UUID.fromString(txId)
        );
        assertEquals(Boolean.TRUE, fixed);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão bloqueia edição por outro usuário")
    void shouldBlockAnotherUserFromUpdatingBankInstallmentDate() {
        String firstId = createBankInstallmentPurchase("Notebook", LocalDate.of(2026, 1, 25), 3);
        String otherUserToken = registerAndLoginUser();

        TransactionDTO update = bankInstallmentUpdate("Notebook", LocalDate.of(2026, 1, 30), new BigDecimal("200.00"), true);
        given().header("Authorization", "Bearer " + otherUserToken)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + firstId)
                .then().statusCode(404);

        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 25),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão permite pagar somente a parcela selecionada")
    void shouldPayOnlySelectedBankInstallment() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Home", LocalDate.of(2026, 1, 25), 3);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO payment = new TransactionDTO();
        payment.setName("Despesa Parcelada Home (2/3)");
        payment.setType(TransactionType.DESPESA);
        payment.setAmount(new BigDecimal("200.00"));
        payment.setDate(DateUtils.localDateToEpoch(LocalDate.of(2026, 2, 25)));
        payment.setPaid(true);
        payment.setAccountId(bankId);
        payment.setCategoryId(categoryId);
        payment.setIsFixed(false);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + secondId)
                .then().statusCode(200)
                .body("paid", is(true))
                .body("currentInstallment", is(2))
                .body("totalInstallmentsPlan", is(3));

        List<Boolean> paidStates = jdbcTemplate.queryForList(
                "SELECT paid FROM transactions WHERE id = ? OR parent_transaction_id = ? ORDER BY date",
                Boolean.class,
                UUID.fromString(firstId),
                UUID.fromString(firstId)
        );

        assertEquals(List.of(true, true, false), paidStates);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão permite desmarcar pago somente na parcela selecionada")
    void shouldUnpayOnlySelectedBankInstallment() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Unica", LocalDate.of(2026, 1, 25), 3);
        markBankInstallmentSeriesPaid(firstId);

        TransactionDTO payment = bankInstallmentPaidUpdate("Despesa Parcelada Unica (1/3)", LocalDate.of(2026, 1, 25), false);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + firstId)
                .then().statusCode(200)
                .body("paid", is(false))
                .body("currentInstallment", is(1))
                .body("totalInstallmentsPlan", is(3));

        assertInstallmentPaidStates(firstId, false, true, true);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão rejeita paid com data fora de ONLY_THIS")
    void shouldRejectPaidWithDateForBankInstallmentWhenScopeIsFromThisForward() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Futuras", LocalDate.of(2026, 1, 25), 4);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO payment = bankInstallmentPaidUpdate("Despesa Parcelada Futuras (2/4)", LocalDate.of(2026, 2, 28), true);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + secondId)
                .then().statusCode(400)
                .body("message", containsString("somente na parcela selecionada"));

        assertInstallmentPaidStates(firstId, true, false, false, false);
        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 25),
                LocalDate.of(2026, 3, 25),
                LocalDate.of(2026, 4, 25));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão rejeita paid com ALL")
    void shouldRejectAllScopeWhenChangingPaidForBankInstallments() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Todas", LocalDate.of(2026, 1, 25), 3);
        markBankInstallmentSeriesPaid(firstId);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO payment = bankInstallmentPaidUpdate("Despesa Parcelada Todas (2/3)", LocalDate.of(2026, 2, 25), false);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ALL")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + secondId)
                .then().statusCode(400)
                .body("message", containsString("todas as parcelas comuns"));

        assertInstallmentPaidStates(firstId, true, true, true);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão permite liquidar parcela pendente com nova data")
    void shouldPayPendingBankInstallmentWithSettlementDateOnlyThis() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Mistura", LocalDate.of(2026, 1, 25), 3);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );
        BigDecimal balanceBefore = bankBalance();

        TransactionDTO payment = bankInstallmentPaidUpdate("Despesa Parcelada Mistura (2/3)", LocalDate.of(2026, 2, 28), true);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + secondId)
                .then().statusCode(200)
                .body("paid", is(true))
                .body("date", is(DateUtils.localDateToEpoch(LocalDate.of(2026, 2, 28))))
                .body("currentInstallment", is(2))
                .body("totalInstallmentsPlan", is(3));

        assertEquals(0, balanceBefore.subtract(new BigDecimal("200.00")).compareTo(bankBalance()));
        assertInstallmentPaidStates(firstId, true, true, false);
        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Receita parcelada fora do cartão permite receber parcela pendente com nova data")
    void shouldReceivePendingBankInstallmentWithSettlementDateOnlyThis() {
        UUID incomeCategoryId = createCategory("Receita parcelada", "RECEITA");
        String firstId = createBankInstallmentPurchase(
                "Receita Parcelada Home",
                LocalDate.of(2026, 1, 25),
                3,
                true,
                TransactionType.RECEITA,
                incomeCategoryId
        );
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );
        BigDecimal balanceBefore = bankBalance();

        TransactionDTO receipt = bankInstallmentUpdate(
                "Receita Parcelada Home (2/3)",
                LocalDate.of(2026, 2, 28),
                new BigDecimal("200.00"),
                true,
                TransactionType.RECEITA,
                incomeCategoryId
        );

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(receipt)
                .put("/transactions/" + secondId)
                .then().statusCode(200)
                .body("paid", is(true))
                .body("date", is(DateUtils.localDateToEpoch(LocalDate.of(2026, 2, 28))))
                .body("currentInstallment", is(2))
                .body("totalInstallmentsPlan", is(3));

        assertEquals(0, balanceBefore.add(new BigDecimal("200.00")).compareTo(bankBalance()));
        assertInstallmentPaidStates(firstId, true, true, false);
        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 28),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão bloqueia paid com valor diferente")
    void shouldRejectPaidMixedWithAmountForBankInstallments() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Valor Pago", LocalDate.of(2026, 1, 25), 3);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO payment = bankInstallmentPaidUpdate("Despesa Parcelada Valor Pago (2/3)", LocalDate.of(2026, 2, 25), new BigDecimal("250.00"), true);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + secondId)
                .then().statusCode(400)
                .body("message", containsString("status de pagamento separadamente"));

        assertInstallmentPaidStates(firstId, true, false, false);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão bloqueia paid com descrição diferente")
    void shouldRejectPaidMixedWithDescriptionForBankInstallments() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Descricao", LocalDate.of(2026, 1, 25), 3);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO payment = bankInstallmentPaidUpdate("Despesa Parcelada Descricao (2/3)", LocalDate.of(2026, 2, 25), true);
        payment.setDescription("juros indevido no fluxo rapido");

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(payment)
                .put("/transactions/" + secondId)
                .then().statusCode(400)
                .body("message", containsString("status de pagamento separadamente"));

        assertInstallmentPaidStates(firstId, true, false, false);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão bloqueia paid com campos protegidos")
    void shouldRejectPaidMixedWithProtectedFieldsForBankInstallments() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Protegida", LocalDate.of(2026, 1, 25), 3);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );
        UUID anotherAccountId = createAccount("Conta troca parcela", AccountType.BANK, BigDecimal.ZERO, true);
        UUID anotherCategoryId = createCategory("Categoria troca parcela", "DESPESA");

        TransactionDTO withName = bankInstallmentPaidUpdate("Outro nome (2/3)", LocalDate.of(2026, 2, 25), true);
        assertRejectedBankInstallmentPayment(secondId, withName);

        TransactionDTO withType = bankInstallmentPaidUpdate("Despesa Parcelada Protegida (2/3)", LocalDate.of(2026, 2, 25), true);
        withType.setType(TransactionType.RECEITA);
        assertRejectedBankInstallmentPayment(secondId, withType);

        TransactionDTO withAccount = bankInstallmentPaidUpdate("Despesa Parcelada Protegida (2/3)", LocalDate.of(2026, 2, 25), true);
        withAccount.setAccountId(anotherAccountId);
        assertRejectedBankInstallmentPayment(secondId, withAccount);

        TransactionDTO withCategory = bankInstallmentPaidUpdate("Despesa Parcelada Protegida (2/3)", LocalDate.of(2026, 2, 25), true);
        withCategory.setCategoryId(anotherCategoryId);
        assertRejectedBankInstallmentPayment(secondId, withCategory);

        TransactionDTO withInstallments = bankInstallmentPaidUpdate("Despesa Parcelada Protegida (2/3)", LocalDate.of(2026, 2, 25), true);
        withInstallments.setInstallments(4);
        assertRejectedBankInstallmentPayment(secondId, withInstallments);

        assertInstallmentPaidStates(firstId, true, false, false);
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão bloqueia data futura quando o conjunto tem parcela paga")
    void shouldRejectForwardDateChangeWhenBankInstallmentScopeContainsPaidInstallment() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Bloqueada", LocalDate.of(2026, 1, 25), 3, false);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );
        jdbcTemplate.update("UPDATE transactions SET paid = true WHERE id = ?", UUID.fromString(secondId));

        TransactionDTO update = bankInstallmentUpdate("Despesa Parcelada Bloqueada (2/3)", LocalDate.of(2026, 2, 28), new BigDecimal("200.00"), true);

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + secondId)
                .then().statusCode(400)
                .body("message", containsString("parcelas pagas"));

        assertInstallmentDates(firstId,
                LocalDate.of(2026, 1, 25),
                LocalDate.of(2026, 2, 25),
                LocalDate.of(2026, 3, 25));
    }

    @Test
    @DisplayName("Despesa parcelada fora do cartão aplica novo valor deste lançamento em diante")
    void shouldUpdateBankInstallmentAmountsFromThisForward() {
        String firstId = createBankInstallmentPurchase("Despesa Parcelada Valor", LocalDate.of(2026, 1, 25), 3, false);
        String secondId = jdbcTemplate.queryForObject(
                "SELECT id FROM transactions WHERE parent_transaction_id = ? ORDER BY date LIMIT 1",
                String.class,
                UUID.fromString(firstId)
        );

        TransactionDTO update = bankInstallmentUpdate("Despesa Parcelada Valor (2/3)", LocalDate.of(2026, 2, 25), new BigDecimal("150.00"));

        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "FROM_THIS_FORWARD")
                .contentType(ContentType.JSON).body(update)
                .put("/transactions/" + secondId)
                .then().statusCode(200)
                .body("currentInstallment", is(2))
                .body("totalInstallmentsPlan", is(3));

        assertInstallmentAmounts(firstId,
                new BigDecimal("200.00"),
                new BigDecimal("150.00"),
                new BigDecimal("150.00"));
    }

    @Test
    @DisplayName("CENÁRIO 6: Exclusão de Compra no Cartão de Crédito (Restaurar Limite)")
    void shouldDeleteCreditCardTransactionAndRestoreLimit() {
        // 1. Cria o Cartão com 5000 de limite
        UUID cardAccountId = createCreditCardAux("Itaú Black", new BigDecimal("5000.00"));

        // 2. Faz uma compra de 3000 em 10 vezes
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Geladeira Inteligente");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("3000.00"));
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(false);
        dto.setAccountId(cardAccountId);
        dto.setCategoryId(categoryId);
        dto.setInstallments(10);
        dto.setIsFixed(false);

        String txId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .extract().path("id");

        // Valida que o limite caiu para 2000 (5000 - 3000)
        given().header("Authorization", "Bearer " + token).get("/cards")
                .then().body("find { it.name == 'Itaú Black' }.currentLimit", is(2000.0f));

        // 3. O usuário se arrepende e exclui a transação
        given().header("Authorization", "Bearer " + token)
                .delete("/transactions/" + txId)
                .then().statusCode(200);

        // 4. Valida que o limite voltou para 5000 magicamente!
        given().header("Authorization", "Bearer " + token).get("/cards")
                .then().body("find { it.name == 'Itaú Black' }.currentLimit", is(5000.0f));
    }

    private List<Integer> runConcurrentInvoiceOperations(Callable<Integer> first, Callable<Integer> second)
            throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            // Hold the source balance row until both requests are waiting, directly or through each other.
            int blockingPid;
            try (var statement = connection.prepareStatement(
                    "SELECT pg_backend_pid() FROM accounts WHERE id = ? FOR NO KEY UPDATE")) {
                statement.setObject(1, walletId);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    blockingPid = rows.getInt(1);
                }
            }
            var firstResponse = executor.submit(first);
            var secondResponse = executor.submit(second);
            try {
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
                while (blockedInvoiceOperations(blockingPid) < 2) {
                    assertTrue(System.nanoTime() < deadline, "Both payment operations must reach the lock");
                    Thread.sleep(25);
                }
            } finally {
                connection.rollback();
            }
            return List.of(firstResponse.get(15, TimeUnit.SECONDS), secondResponse.get(15, TimeUnit.SECONDS))
                    .stream().sorted().toList();
        } finally {
            executor.shutdownNow();
        }
    }

    private int blockedInvoiceOperations(int rootPid) {
        return jdbcTemplate.queryForObject("""
                WITH RECURSIVE waiting(pid) AS (
                    SELECT CAST(? AS integer)
                    UNION
                    SELECT activity.pid FROM pg_stat_activity activity
                    JOIN waiting ON waiting.pid = ANY(pg_blocking_pids(activity.pid))
                )
                SELECT count(*) - 1 FROM waiting
                """, Integer.class, rootPid);
    }

    @Test
    @DisplayName("Despesa fixa no cartao projeta uma cobranca 1/1 fixa por fatura e consome limite so da primeira")
    void shouldProjectFixedCreditCardExpenseMonthlyConsumingLimitOnlyOnce() {
        UUID cardAccount = createCreditCardAux("Cartao Fixo", new BigDecimal("1000.00"));

        TransactionDTO fixed = new TransactionDTO();
        fixed.setName("Assinatura");
        fixed.setType(TransactionType.DESPESA);
        fixed.setAmount(new BigDecimal("100.00"));
        fixed.setDate(DateUtils.localDateToEpoch(LocalDate.now(DateUtils.zoneId)));
        fixed.setPaid(false);
        fixed.setIsFixed(true);
        fixed.setRecurrenceFrequency(RecurrenceFrequency.MONTHLY);
        fixed.setAccountId(cardAccount);
        fixed.setCategoryId(categoryId);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(fixed).post("/transactions")
                .then().statusCode(200);

        List<Map<String, Object>> items = jdbcTemplate.queryForList("""
                SELECT ip.name, ip.fixed, ip.current_installment, ip.total_installments_plan, ip.amount,
                       i.id AS invoice_id, i.year, i.month
                FROM installment_plan ip
                JOIN invoicess i ON i.id = ip.invoices_id
                JOIN credit_cards c ON c.id = i.credit_card_id
                WHERE c.account_id = ? AND ip.deleted_at IS NULL
                ORDER BY i.year, i.month
                """, cardAccount);

        // compra + 13 projecoes mensais (ate o fim do mes +13), uma por fatura
        assertEquals(14, items.size());
        assertEquals(14, items.stream().map(item -> item.get("invoice_id")).distinct().count());
        for (Map<String, Object> item : items) {
            assertEquals("Assinatura", item.get("name"));
            assertEquals(true, item.get("fixed"));
            assertEquals(1, item.get("current_installment"));
            assertEquals(1, item.get("total_installments_plan"));
            assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) item.get("amount")));
        }

        UUID firstInvoice = (UUID) items.get(0).get("invoice_id");
        assertEquals(0, new BigDecimal("900.00").compareTo(invoiceCardLimit(firstInvoice)));
    }

    @Test
    @DisplayName("Editar item de fatura sem enviar a data salva em ONLY_THIS e FROM_THIS_FORWARD (fixo no cartao)")
    void shouldUpdateFixedCreditCardInvoiceItemWithoutDate() {
        UUID cardAccount = createCreditCardAux("Cartao Edicao Fixo", new BigDecimal("1000.00"));
        createCardPurchase(cardAccount, "Assinatura", new BigDecimal("24.90"), LocalDate.now(DateUtils.zoneId), 1, true);

        List<Map<String, Object>> items = cardInvoiceItems(cardAccount);
        UUID firstId = (UUID) items.get(0).get("id");
        UUID firstInvoice = (UUID) items.get(0).get("invoice_id");
        UUID secondId = (UUID) items.get(1).get("id");
        UUID secondInvoice = (UUID) items.get(1).get("invoice_id");

        putInvoiceItem(firstInvoice, firstId, "ONLY_THIS", cardItemUpdate("Assinatura", new BigDecimal("25.90"), cardAccount, true), 200);
        assertEquals(0, new BigDecimal("25.90").compareTo(installmentAmount(firstId)));
        assertEquals(0, new BigDecimal("24.90").compareTo(installmentAmount(secondId)));

        putInvoiceItem(secondInvoice, secondId, "FROM_THIS_FORWARD", cardItemUpdate("Assinatura", new BigDecimal("26.90"), cardAccount, true), 200);
        List<Map<String, Object>> after = cardInvoiceItems(cardAccount);
        assertEquals(0, new BigDecimal("25.90").compareTo((BigDecimal) after.get(0).get("amount")));
        for (int i = 1; i < after.size(); i++) {
            assertEquals(0, new BigDecimal("26.90").compareTo((BigDecimal) after.get(i).get("amount")));
        }
    }

    @Test
    @DisplayName("Editar item de fatura a vista e parcelado sem enviar a data salva sem erro")
    void shouldUpdateSingleAndInstallmentInvoiceItemWithoutDate() {
        UUID cardAccount = createCreditCardAux("Cartao Edicao Parcelas", new BigDecimal("2000.00"));
        LocalDate today = LocalDate.now(DateUtils.zoneId);
        createCardPurchase(cardAccount, "Avista", new BigDecimal("50.00"), today, 1, false);
        createCardPurchase(cardAccount, "Parcelada", new BigDecimal("300.00"), today, 3, false);

        List<Map<String, Object>> items = cardInvoiceItems(cardAccount);
        Map<String, Object> single = items.stream().filter(i -> "Avista".equals(i.get("name"))).findFirst().orElseThrow();
        List<Map<String, Object>> parcels = items.stream().filter(i -> String.valueOf(i.get("name")).startsWith("Parcelada")).toList();
        assertEquals(3, parcels.size());

        putInvoiceItem((UUID) single.get("invoice_id"), (UUID) single.get("id"), "ONLY_THIS",
                cardItemUpdate("Avista", new BigDecimal("55.00"), cardAccount, false), 200);
        assertEquals(0, new BigDecimal("55.00").compareTo(installmentAmount((UUID) single.get("id"))));

        Map<String, Object> firstParcel = parcels.get(0);
        putInvoiceItem((UUID) firstParcel.get("invoice_id"), (UUID) firstParcel.get("id"), "ONLY_THIS",
                cardItemUpdate("Parcelada", new BigDecimal("101.00"), cardAccount, false), 200);
        assertEquals(0, new BigDecimal("101.00").compareTo(installmentAmount((UUID) firstParcel.get("id"))));
    }

    @Test
    @DisplayName("Editar item de fatura enviando outra data move o item para a fatura correta")
    void shouldMoveInvoiceItemWhenDateChanges() {
        UUID cardAccount = createCreditCardAux("Cartao Edicao Data", new BigDecimal("1000.00"));
        LocalDate today = LocalDate.now(DateUtils.zoneId);
        createCardPurchase(cardAccount, "Avista", new BigDecimal("50.00"), today, 1, false);

        Map<String, Object> item = cardInvoiceItems(cardAccount).get(0);
        UUID itemId = (UUID) item.get("id");
        UUID oldInvoice = (UUID) item.get("invoice_id");

        TransactionDTO update = cardItemUpdate("Avista", new BigDecimal("50.00"), cardAccount, false);
        update.setDate(DateUtils.localDateToEpoch(today.plusMonths(2)));
        putInvoiceItem(oldInvoice, itemId, "ONLY_THIS", update, 200);

        UUID newInvoice = jdbcTemplate.queryForObject(
                "SELECT invoices_id FROM installment_plan WHERE id = ?", UUID.class, itemId);
        assertNotEquals(oldInvoice, newInvoice);
    }

    @Test
    @DisplayName("Acrescimo em item de fatura preserva o valor original e o custo e original + acrescimo")
    void shouldKeepOriginalAmountWhenSurchargeIsAppliedToInvoiceItem() {
        UUID cardAccount = createCreditCardAux("Cartao Composicao", new BigDecimal("1000.00"));
        createCardPurchase(cardAccount, "Avista", new BigDecimal("24.90"), LocalDate.now(DateUtils.zoneId), 1, false);
        Map<String, Object> item = cardInvoiceItems(cardAccount).get(0);
        UUID itemId = (UUID) item.get("id");
        UUID invoiceId = (UUID) item.get("invoice_id");
        BigDecimal limitBefore = invoiceCardLimit(invoiceId);

        TransactionDTO update = cardItemUpdate("Avista", new BigDecimal("25.90"), cardAccount, false);
        update.setOriginalAmount(new BigDecimal("24.90"));
        update.setSurchargeAmount(new BigDecimal("1.00"));
        putInvoiceItem(invoiceId, itemId, "ONLY_THIS", update, 200);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT amount, original_amount, surcharge_amount FROM installment_plan WHERE id = ?", itemId);
        assertEquals(0, new BigDecimal("25.90").compareTo((BigDecimal) row.get("amount")));
        assertEquals(0, new BigDecimal("24.90").compareTo((BigDecimal) row.get("original_amount")));
        assertEquals(0, new BigDecimal("1.00").compareTo((BigDecimal) row.get("surcharge_amount")));
        assertEquals(0, new BigDecimal("25.90").compareTo(invoiceAmount(invoiceId)));
        assertEquals(0, limitBefore.subtract(new BigDecimal("1.00")).compareTo(invoiceCardLimit(invoiceId)));
    }

    @Test
    @DisplayName("Editar item de fatura paga e recusado e o valor permanece inalterado")
    void shouldRejectInvoiceItemUpdateWhenInvoiceIsPaid() {
        UUID cardAccount = createCreditCardAux("Cartao Fatura Paga Edicao", new BigDecimal("1000.00"));
        createCardPurchase(cardAccount, "Avista", new BigDecimal("100.00"), LocalDate.now(DateUtils.zoneId), 1, false);
        Map<String, Object> item = cardInvoiceItems(cardAccount).get(0);
        UUID itemId = (UUID) item.get("id");
        UUID invoiceId = (UUID) item.get("invoice_id");
        BigDecimal limitBefore = invoiceCardLimit(invoiceId);
        jdbcTemplate.update("UPDATE invoicess SET paid = true WHERE id = ?", invoiceId);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).queryParam("operationScope", "ONLY_THIS")
                .body(cardItemUpdate("Avista", new BigDecimal("150.00"), cardAccount, false))
                .put("/invoices/" + invoiceId + "/items/" + itemId)
                .then().statusCode(400).body(containsString("Não é possível alterar fatura paga"));

        assertEquals(0, new BigDecimal("100.00").compareTo(installmentAmount(itemId)));
        assertEquals(0, new BigDecimal("100.00").compareTo(invoiceAmount(invoiceId)));
        assertEquals(0, limitBefore.compareTo(invoiceCardLimit(invoiceId)));
    }

    @Test
    @DisplayName("Editar parcela paga ou removida pela rota de fatura e bloqueado e o valor permanece inalterado")
    void shouldRejectInvoiceItemUpdateWhenInstallmentIsPaidOrRemoved() {
        UUID cardAccount = createCreditCardAux("Cartao Parcela Bloqueada", new BigDecimal("1000.00"));
        createCardPurchase(cardAccount, "Paga", new BigDecimal("100.00"), LocalDate.now(DateUtils.zoneId), 1, false);
        createCardPurchase(cardAccount, "Removida", new BigDecimal("60.00"), LocalDate.now(DateUtils.zoneId), 1, false);
        List<Map<String, Object>> items = cardInvoiceItems(cardAccount);
        Map<String, Object> paid = items.stream().filter(i -> "Paga".equals(i.get("name"))).findFirst().orElseThrow();
        Map<String, Object> removed = items.stream().filter(i -> "Removida".equals(i.get("name"))).findFirst().orElseThrow();
        UUID paidId = (UUID) paid.get("id");
        UUID removedId = (UUID) removed.get("id");
        UUID invoiceId = (UUID) paid.get("invoice_id");
        BigDecimal invoiceBefore = invoiceAmount(invoiceId);
        BigDecimal limitBefore = invoiceCardLimit(invoiceId);
        jdbcTemplate.update("UPDATE installment_plan SET paid = true WHERE id = ?", paidId);
        jdbcTemplate.update("UPDATE installment_plan SET deleted_at = 1 WHERE id = ?", removedId);

        for (Object[] attempt : new Object[][]{{paidId, "Paga", "150.00"}, {removedId, "Removida", "90.00"}}) {
            given().header("Authorization", "Bearer " + token)
                    .contentType(ContentType.JSON).queryParam("operationScope", "ONLY_THIS")
                    .body(cardItemUpdate((String) attempt[1], new BigDecimal((String) attempt[2]), cardAccount, false))
                    .put("/invoices/" + invoiceId + "/items/" + attempt[0])
                    .then().statusCode(400).body(containsString("Não é possível alterar parcela paga ou removida"));
        }

        assertEquals(0, new BigDecimal("100.00").compareTo(installmentAmount(paidId)));
        assertEquals(0, new BigDecimal("60.00").compareTo(installmentAmount(removedId)));
        assertEquals(0, invoiceBefore.compareTo(invoiceAmount(invoiceId)));
        assertEquals(0, limitBefore.compareTo(invoiceCardLimit(invoiceId)));
    }

    @Test
    @DisplayName("Editar item de fatura de outro usuario e negado e nada e alterado")
    void shouldRejectInvoiceItemUpdateFromAnotherUser() {
        UUID cardAccount = createCreditCardAux("Cartao Outro Usuario", new BigDecimal("1000.00"));
        createCardPurchase(cardAccount, "Avista", new BigDecimal("100.00"), LocalDate.now(DateUtils.zoneId), 1, false);
        Map<String, Object> item = cardInvoiceItems(cardAccount).get(0);
        UUID itemId = (UUID) item.get("id");
        UUID invoiceId = (UUID) item.get("invoice_id");
        BigDecimal limitBefore = invoiceCardLimit(invoiceId);

        String otherEmail = "invoice_edit_" + UUID.randomUUID() + "@test.com";
        InsertUpdateUserDTO otherUser = new InsertUpdateUserDTO();
        otherUser.setUsername("Outro usuário");
        otherUser.setEmail(otherEmail);
        otherUser.setPassword("123456");
        given().contentType(ContentType.JSON).body(otherUser).post("/users/register").then().statusCode(200);
        verifyEmail(otherEmail);
        UserLoginDTO otherLogin = UserLoginDTO.builder().email(otherEmail).password("123456").build();
        String otherToken = given().contentType(ContentType.JSON).body(otherLogin).post("/auth")
                .then().statusCode(200).extract().path("tokens.accessToken");

        given().header("Authorization", "Bearer " + otherToken)
                .contentType(ContentType.JSON).queryParam("operationScope", "ONLY_THIS")
                .body(cardItemUpdate("Invasor", new BigDecimal("1.00"), cardAccount, false))
                .put("/invoices/" + invoiceId + "/items/" + itemId)
                .then().statusCode(400).body(containsString("Fatura não pertence ao usuário autenticado"));

        assertEquals(0, new BigDecimal("100.00").compareTo(installmentAmount(itemId)));
        assertEquals(0, new BigDecimal("100.00").compareTo(invoiceAmount(invoiceId)));
        assertEquals(0, limitBefore.compareTo(invoiceCardLimit(invoiceId)));
        assertEquals("Avista", jdbcTemplate.queryForObject(
                "SELECT name FROM installment_plan WHERE id = ?", String.class, itemId).replaceAll(" \\d+/\\d+$", ""));
    }

    @Test
    @DisplayName("Aumentar item de fatura acima do limite disponivel e recusado e mantem valor e limite")
    void shouldRejectInvoiceItemUpdateThatExceedsCardLimit() {
        UUID cardAccount = createCreditCardAux("Cartao Limite Estouro", new BigDecimal("200.00"));
        createCardPurchase(cardAccount, "Avista", new BigDecimal("100.00"), LocalDate.now(DateUtils.zoneId), 1, false);
        Map<String, Object> item = cardInvoiceItems(cardAccount).get(0);
        UUID itemId = (UUID) item.get("id");
        UUID invoiceId = (UUID) item.get("invoice_id");
        BigDecimal limitBefore = invoiceCardLimit(invoiceId);
        assertEquals(0, new BigDecimal("100.00").compareTo(limitBefore));

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).queryParam("operationScope", "ONLY_THIS")
                .body(cardItemUpdate("Avista", new BigDecimal("250.00"), cardAccount, false))
                .put("/invoices/" + invoiceId + "/items/" + itemId)
                .then().statusCode(400).body(containsString("Limite insuficiente."));

        assertEquals(0, new BigDecimal("100.00").compareTo(installmentAmount(itemId)));
        assertEquals(0, new BigDecimal("100.00").compareTo(invoiceAmount(invoiceId)));
        assertEquals(0, limitBefore.compareTo(invoiceCardLimit(invoiceId)));
    }

    @Test
    @DisplayName("Editar valor de parcela com FROM_THIS_FORWARD iguala o valor da 2a parcela em diante e preserva a 1a")
    void shouldApplyAmountFromThisForwardOnlyToSelectedAndLaterInstallments() {
        UUID cardAccount = createCreditCardAux("Cartao Valor Adiante", new BigDecimal("2000.00"));
        createCardPurchase(cardAccount, "Parcelada", new BigDecimal("300.00"), LocalDate.now(DateUtils.zoneId), 3, false);
        List<Map<String, Object>> parcels = cardInvoiceItems(cardAccount);
        assertEquals(3, parcels.size());
        UUID invoiceId = (UUID) parcels.get(1).get("invoice_id");
        BigDecimal limitBefore = invoiceCardLimit(invoiceId);
        assertEquals(0, new BigDecimal("1700.00").compareTo(limitBefore));

        putInvoiceItem(invoiceId, (UUID) parcels.get(1).get("id"), "FROM_THIS_FORWARD",
                cardItemUpdate("Parcelada", new BigDecimal("120.00"), cardAccount, false), 200);

        assertEquals(0, new BigDecimal("100.00").compareTo(installmentAmount((UUID) parcels.get(0).get("id"))));
        assertEquals(0, new BigDecimal("120.00").compareTo(installmentAmount((UUID) parcels.get(1).get("id"))));
        assertEquals(0, new BigDecimal("120.00").compareTo(installmentAmount((UUID) parcels.get(2).get("id"))));
        assertEquals(0, new BigDecimal("100.00").compareTo(invoiceAmount((UUID) parcels.get(0).get("invoice_id"))));
        assertEquals(0, new BigDecimal("120.00").compareTo(invoiceAmount((UUID) parcels.get(1).get("invoice_id"))));
        assertEquals(0, new BigDecimal("120.00").compareTo(invoiceAmount((UUID) parcels.get(2).get("invoice_id"))));
        BigDecimal purchaseTotal = jdbcTemplate.queryForObject(
                "SELECT t.amount FROM transactions t JOIN installment_plan ip ON ip.purchase_id = t.id WHERE ip.id = ?",
                BigDecimal.class, parcels.get(0).get("id"));
        assertEquals(0, new BigDecimal("340.00").compareTo(purchaseTotal));
        assertEquals(0, new BigDecimal("1660.00").compareTo(invoiceCardLimit(invoiceId)));
    }

    @Test
    @DisplayName("Criar lancamento sem data continua sendo recusado")
    void shouldRejectCreateTransactionWithoutDate() {
        TransactionDTO dto = new TransactionDTO();
        dto.setName("Sem data");
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("10.00"));
        dto.setPaid(false);
        dto.setIsFixed(false);
        dto.setAccountId(walletId);
        dto.setCategoryId(categoryId);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(400).body(containsString("A data é obrigatória"));
    }

    private void createCardPurchase(UUID cardAccount, String name, BigDecimal amount, LocalDate date,
                                    int installments, boolean fixed) {
        TransactionDTO dto = cardItemUpdate(name, amount, cardAccount, fixed);
        dto.setDate(DateUtils.localDateToEpoch(date));
        if (!fixed) {
            dto.setInstallments(installments);
        }
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200);
    }

    private TransactionDTO cardItemUpdate(String name, BigDecimal amount, UUID cardAccount, boolean fixed) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(amount);
        dto.setPaid(false);
        dto.setIsFixed(fixed);
        if (fixed) {
            dto.setRecurrenceFrequency(RecurrenceFrequency.MONTHLY);
        }
        dto.setAccountId(cardAccount);
        dto.setCategoryId(categoryId);
        return dto;
    }

    private List<Map<String, Object>> cardInvoiceItems(UUID cardAccount) {
        return jdbcTemplate.queryForList("""
                SELECT ip.id, ip.name, ip.amount, i.id AS invoice_id
                FROM installment_plan ip
                JOIN invoicess i ON i.id = ip.invoices_id
                JOIN credit_cards c ON c.id = i.credit_card_id
                WHERE c.account_id = ? AND ip.deleted_at IS NULL
                ORDER BY i.year, i.month, ip.current_installment
                """, cardAccount);
    }

    private BigDecimal installmentAmount(UUID installmentId) {
        return jdbcTemplate.queryForObject("SELECT amount FROM installment_plan WHERE id = ?", BigDecimal.class, installmentId);
    }

    private void putInvoiceItem(UUID invoiceId, UUID installmentId, String scope, TransactionDTO dto, int expectedStatus) {
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).queryParam("operationScope", scope).body(dto)
                .put("/invoices/" + invoiceId + "/items/" + installmentId)
                .then().statusCode(expectedStatus);
    }

    private UUID createInvoiceForPayment(UUID cardAccount, LocalDate date) {
        TransactionDTO purchase = new TransactionDTO();
        purchase.setName("Compra");
        purchase.setType(TransactionType.DESPESA);
        purchase.setAmount(new BigDecimal("100.00"));
        purchase.setDate(DateUtils.localDateToEpoch(date));
        purchase.setPaid(false);
        purchase.setIsFixed(false);
        purchase.setAccountId(cardAccount);
        purchase.setCategoryId(categoryId);
        purchase.setInstallments(1);
        String purchaseId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(purchase).post("/transactions")
                .then().statusCode(200).extract().path("id");
        return jdbcTemplate.queryForObject(
                "SELECT invoices_id FROM installment_plan WHERE purchase_id = ?", UUID.class, UUID.fromString(purchaseId));
    }

    private int payInvoice(UUID invoice) {
        InvoicePaymentRequestDTO request = new InvoicePaymentRequestDTO();
        request.setAccountId(walletId);
        request.setAmount(new BigDecimal("70.00"));
        request.setPaymentDate(DateUtils.localDateToEpoch(LocalDate.of(2025, 3, 1)));
        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(request).post("/invoices/" + invoice + "/payments").statusCode();
    }

    private BigDecimal invoiceAmount(UUID invoice) {
        return jdbcTemplate.queryForObject("SELECT amount FROM invoicess WHERE id = ?", BigDecimal.class, invoice);
    }

    private BigDecimal accountBalance(UUID account) {
        return jdbcTemplate.queryForObject("SELECT current_balance FROM accounts WHERE id = ?", BigDecimal.class, account);
    }

    private BigDecimal invoiceCardLimit(UUID invoice) {
        return jdbcTemplate.queryForObject("""
                SELECT c.current_limit FROM credit_cards c
                JOIN invoicess i ON i.credit_card_id = c.id WHERE i.id = ?
                """, BigDecimal.class, invoice);
    }

    private int activeInvoicePayments(UUID invoice) {
        return jdbcTemplate.queryForObject("""
                SELECT count(*) FROM transactions
                WHERE target_invoice_id = ? AND type = 'PAGAMENTO_FATURA' AND deleted_at IS NULL
                """, Integer.class, invoice);
    }

    private UUID createCreditCardAux(String name, BigDecimal limit) {
        CreditCardDTO cardDto = new CreditCardDTO();
        cardDto.setName(name);
        cardDto.setTotalLimit(limit);
        cardDto.setCloseDay(10);
        cardDto.setBestDay(15);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(cardDto).post("/cards")
                .then().statusCode(200);

        String idStr = given().header("Authorization", "Bearer " + token).get("/cards")
                .then().extract().path("find { it.name == '" + name + "' }.accountId");

        return UUID.fromString(idStr);
    }

    private String createTransfer(String name, BigDecimal amount) {
        TransactionDTO dto = transferUpdateDto(name, amount, walletId, bankId, true);

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("id", notNullValue())
                .body("parentTransactionId", nullValue())
                .extract().path("id");
    }

    private String createBankInstallmentPurchase(String name, LocalDate date, int installments) {
        return createBankInstallmentPurchase(name, date, installments, true);
    }

    private String createBankInstallmentPurchase(String name, LocalDate date, int installments, boolean paid) {
        return createBankInstallmentPurchase(name, date, installments, paid, TransactionType.DESPESA, categoryId);
    }

    private String createBankSingleExpense(String name, LocalDate date, boolean paid) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("300.00"));
        dto.setDate(DateUtils.localDateToEpoch(date));
        dto.setPaid(paid);
        dto.setAccountId(bankId);
        dto.setCategoryId(categoryId);
        dto.setIsFixed(false);
        dto.setInstallments(1);

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("id", notNullValue())
                .extract().path("id");
    }

    private String createBankFixedExpense(String name, LocalDate date) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(TransactionType.DESPESA);
        dto.setAmount(new BigDecimal("100.00"));
        dto.setDate(DateUtils.localDateToEpoch(date));
        dto.setPaid(false);
        dto.setAccountId(bankId);
        dto.setCategoryId(categoryId);
        dto.setIsFixed(true);
        dto.setInstallments(1);
        dto.setRecurrenceFrequency(RecurrenceFrequency.MONTHLY);

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("id", notNullValue())
                .extract().path("id");
    }

    private String createBankInstallmentPurchase(
            String name,
            LocalDate date,
            int installments,
            boolean paid,
            TransactionType type,
            UUID transactionCategoryId) {
        return createBankInstallmentPurchase(
                name,
                date,
                installments,
                paid,
                type,
                transactionCategoryId,
                new BigDecimal("600.00")
        );
    }

    private String createBankInstallmentPurchase(
            String name,
            LocalDate date,
            int installments,
            boolean paid,
            TransactionType type,
            UUID transactionCategoryId,
            BigDecimal amount) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(type);
        dto.setAmount(amount);
        dto.setDate(DateUtils.localDateToEpoch(date));
        dto.setPaid(paid);
        dto.setAccountId(bankId);
        dto.setCategoryId(transactionCategoryId);
        dto.setIsFixed(false);
        dto.setInstallments(installments);

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(dto).post("/transactions")
                .then().statusCode(200)
                .body("currentInstallment", is(1))
                .body("totalInstallmentsPlan", is(installments))
                .extract().path("id");
    }

    private UUID createCategory(String name, String categoryType) {
        CategoryDTO cat = new CategoryDTO();
        cat.setName(name + " " + System.nanoTime());
        cat.setCategoryType(categoryType);
        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(cat).post("/categories")
                .then().statusCode(200).extract().as(CategoryResponseDTO.class).getId();
    }

    private TransactionDTO bankInstallmentUpdate(String name, LocalDate date) {
        return bankInstallmentUpdate(name, date, new BigDecimal("200.00"), false);
    }

    private TransactionDTO bankInstallmentUpdate(String name, LocalDate date, BigDecimal amount) {
        return bankInstallmentUpdate(name, date, amount, false);
    }

    private TransactionDTO bankInstallmentUpdate(String name, LocalDate date, BigDecimal amount, boolean paid) {
        return bankInstallmentUpdate(name, date, amount, paid, TransactionType.DESPESA, categoryId);
    }

    private TransactionDTO bankInstallmentUpdate(
            String name,
            LocalDate date,
            BigDecimal amount,
            boolean paid,
            TransactionType type,
            UUID transactionCategoryId) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(type);
        dto.setAmount(amount);
        dto.setDate(DateUtils.localDateToEpoch(date));
        dto.setPaid(paid);
        dto.setAccountId(bankId);
        dto.setCategoryId(transactionCategoryId);
        dto.setIsFixed(false);
        return dto;
    }

    private TransactionDTO bankInstallmentPaidUpdate(String name, LocalDate date, boolean paid) {
        return bankInstallmentPaidUpdate(name, date, new BigDecimal("200.00"), paid);
    }

    private TransactionDTO bankInstallmentPaidUpdate(String name, LocalDate date, BigDecimal amount, boolean paid) {
        TransactionDTO dto = bankInstallmentUpdate(name, date, amount);
        dto.setPaid(paid);
        return dto;
    }

    private void assertInstallmentDates(String firstId, LocalDate... expectedDates) {
        List<Long> dates = jdbcTemplate.queryForList(
                "SELECT date FROM transactions WHERE id = ? OR parent_transaction_id = ? ORDER BY date",
                Long.class,
                UUID.fromString(firstId),
                UUID.fromString(firstId)
        );

        assertEquals(expectedDates.length, dates.size());
        for (int index = 0; index < expectedDates.length; index++) {
            assertEquals(expectedDates[index], DateUtils.epochToLocalDate(dates.get(index)));
        }
    }

    private void assertInstallmentPaidStates(String firstId, Boolean... expectedPaidStates) {
        List<Boolean> paidStates = jdbcTemplate.queryForList(
                "SELECT paid FROM transactions WHERE id = ? OR parent_transaction_id = ? ORDER BY date",
                Boolean.class,
                UUID.fromString(firstId),
                UUID.fromString(firstId)
        );

        assertEquals(List.of(expectedPaidStates), paidStates);
    }

    private void assertInstallmentAmounts(String firstId, BigDecimal... expectedAmounts) {
        List<BigDecimal> amounts = jdbcTemplate.queryForList(
                "SELECT amount FROM transactions WHERE (id = ? OR parent_transaction_id = ?) AND deleted_at IS NULL ORDER BY date",
                BigDecimal.class,
                UUID.fromString(firstId),
                UUID.fromString(firstId)
        );

        assertEquals(expectedAmounts.length, amounts.size());
        for (int index = 0; index < expectedAmounts.length; index++) {
            assertEquals(0, expectedAmounts[index].compareTo(amounts.get(index)));
        }
    }

    private void assertActiveInstallmentNames(String firstId, String... expectedNames) {
        List<String> names = jdbcTemplate.queryForList(
                "SELECT name FROM transactions WHERE (id = ? OR parent_transaction_id = ?) AND deleted_at IS NULL ORDER BY date",
                String.class,
                UUID.fromString(firstId),
                UUID.fromString(firstId)
        );

        assertEquals(List.of(expectedNames), names);
    }

    private void markBankInstallmentSeriesPaid(String firstId) {
        jdbcTemplate.update(
                "UPDATE transactions SET paid = true WHERE id = ? OR parent_transaction_id = ?",
                UUID.fromString(firstId),
                UUID.fromString(firstId)
        );
    }

    private BigDecimal bankBalance() {
        return jdbcTemplate.queryForObject(
                "SELECT current_balance FROM accounts WHERE id = ?",
                BigDecimal.class,
                bankId
        );
    }

    private void assertRejectedBankInstallmentPayment(String transactionId, TransactionDTO dto) {
        given().header("Authorization", "Bearer " + token)
                .queryParam("operationScope", "ONLY_THIS")
                .contentType(ContentType.JSON).body(dto)
                .put("/transactions/" + transactionId)
                .then().statusCode(400)
                .body("message", containsString("status de pagamento separadamente"));
    }

    private String registerAndLoginUser() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String email = "trans_other_" + unique + "@test.com";
        InsertUpdateUserDTO user = new InsertUpdateUserDTO();
        user.setUsername("Outro Usuario " + unique);
        user.setEmail(email);
        user.setPassword("123456");
        given().contentType(ContentType.JSON).body(user).post("/users/register").then().statusCode(200);
        verifyEmail(email);

        UserLoginDTO login = UserLoginDTO.builder().email(email).password("123456").build();
        return given().contentType(ContentType.JSON).body(login).post("/auth")
                .then().statusCode(200)
                .extract().path("tokens.accessToken");
    }

    private UUID createAccount(String name, AccountType type, BigDecimal initialBalance, boolean calculateBalance) {
        AccountDTO account = new AccountDTO();
        account.setName(name + " " + System.nanoTime());
        account.setType(type);
        account.setInitialBalance(initialBalance);
        account.setCalculateBalance(calculateBalance);

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account).post("/accounts")
                .then().statusCode(200)
                .extract().as(AccountResponseDTO.class).getId();
    }

    private TransactionDTO transferUpdateDto(String name, BigDecimal amount, UUID originAccountId, UUID targetAccountId, boolean paid) {
        TransactionDTO dto = new TransactionDTO();
        dto.setName(name);
        dto.setType(TransactionType.TRANSFERENCIA);
        dto.setAmount(amount);
        dto.setDate(DateUtils.getEpochNow());
        dto.setPaid(paid);
        dto.setAccountId(originAccountId);
        dto.setTargetAccountId(targetAccountId);
        dto.setIsFixed(false);
        return dto;
    }

    private List<Map<String, Object>> listTransfersByName(String name) {
        return given().header("Authorization", "Bearer " + token)
                .param("start", DateUtils.getEpochNow() - 86400000L)
                .param("end", DateUtils.getEpochNow() + 86400000L)
                .get("/transactions")
                .then().statusCode(200)
                .extract().jsonPath().getList("findAll { it.name == '" + name + "' }");
    }

    private String findIncomingIdForParent(String parentId) {
        return given().header("Authorization", "Bearer " + token)
                .param("start", DateUtils.getEpochNow() - 86400000L)
                .param("end", DateUtils.getEpochNow() + 86400000L)
                .get("/transactions")
                .then().statusCode(200)
                .extract().path("find { it.parentTransactionId == '" + parentId + "' }.id");
    }

    private Map<String, Object> findByType(List<Map<String, Object>> transfers, String type) {
        return transfers.stream()
                .filter(tx -> type.equals(tx.get("type")))
                .findFirst()
                .orElseThrow();
    }

    private void assertNoTransfersByName(String name) {
        given().header("Authorization", "Bearer " + token)
                .param("start", DateUtils.getEpochNow() - 86400000L)
                .param("end", DateUtils.getEpochNow() + 86400000L)
                .get("/transactions")
                .then().statusCode(200)
                .body("findAll { it.name == '" + name + "' }", hasSize(0));
    }
}
