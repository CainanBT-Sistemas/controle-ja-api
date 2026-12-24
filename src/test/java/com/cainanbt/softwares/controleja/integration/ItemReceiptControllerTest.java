package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;

class ItemReceiptControllerTest extends BaseTest {
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.cainanbt.softwares.controleja.services.AccountActionEmailSender emailSender;
    @Autowired JdbcTemplate jdbc;
    private String token;
    private String account;
    private String category;
    private long date;

    @BeforeEach
    void setup() {
        String email = "items-" + UUID.randomUUID() + "@test.com";
        String user = given().contentType(ContentType.JSON)
                .body(Map.of("username", "Item tester", "email", email, "password", "123456"))
                .post("/users/register").then().statusCode(200).extract().path("id");
        verifyEmail(email);
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE id = ?", UUID.fromString(user));
        token = given().contentType(ContentType.JSON).body(Map.of("email", email, "password", "123456"))
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");
        account = request().body(Map.of("name", "Recebimentos", "type", "BANK", "initialBalance", 1000))
                .post("/accounts").then().statusCode(200).extract().path("id");
        category = request().body(Map.of("name", "Geral", "categoryType", "DESPESA"))
                .post("/categories").then().statusCode(200).extract().path("id");
        date = DateUtils.getEpochNow();
    }

    @Test
    void reimbursementsCreditOnlyOnceAndKeepExpensePaymentIndependent() {
        String owner = create("DESPESA", true);
        var summary = request().get(path(owner)).then().statusCode(200)
                .body("enabled", is(true)).body("undetailedAmount", is(80.0f))
                .extract().jsonPath();
        String item = summary.getString("items[0].id");
        UUID key = UUID.randomUUID();
        Map<String, Object> body = receipt(item, key, 120);
        String receipt = request().body(body).post(path(owner)).then().statusCode(200)
                .body("receivedAmount", is(120.0f)).body("outstandingAmount", is(120.0f))
                .extract().path("receipts[0].id");
        request().body(body).post(path(owner)).then().statusCode(200).body("receipts", hasSize(1));
        assertBalance("800.00");
        Map<String,Object> renamed=base("DESPESA",true,true);
        renamed.put("originalAmount",320);renamed.put("interestAmount",0);renamed.put("fineAmount",0);renamed.put("surchargeAmount",0);renamed.put("discountAmount",0);
        renamed.put("items",List.of(Map.of("id",item,"name","Ana renomeada","amount",120),
                Map.of("id",summary.getString("items[1].id"),"name","Bruno","amount",120)));
        request().body(renamed).put("/transactions/"+owner).then().statusCode(200);
        assertBalance("800.00");
        request().body(receipt(item, key, 100)).post(path(owner)).then().statusCode(409);
        request().get("/transactions/" + owner).then().statusCode(200).body("paid", is(true));
        request().post(path(owner) + "/complete").then().statusCode(400);
        request().body(Map.of("requestId",UUID.randomUUID())).post(path(owner)+"/complete").then().statusCode(400);
        request().delete(path(owner) + "/" + receipt).then().statusCode(200)
                .body("receivedAmount", is(0)).body("items[0].status", is("PENDING"));
        request().delete(path(owner) + "/" + receipt).then().statusCode(200);
        assertBalance("680.00");
    }

    @Test
    void incomeCompletionReceivesOnlyRemainderAndReversalReopensIt() {
        String owner = create("RECEITA", false);
        var summary = request().get(path(owner)).then().statusCode(200).extract().jsonPath();
        String first = summary.getString("items[0].id");
        String second = summary.getString("items[1].id");
        String firstReceipt = request().body(receipt(first, UUID.randomUUID(), 120)).post(path(owner))
                .then().statusCode(200).extract().path("receipts[0].id");
        assertIncomeSummary(120);
        request().body(receipt(second, UUID.randomUUID(), 120)).post(path(owner)).then().statusCode(200)
                .body("outstandingAmount", is(80.0f));
        request().get("/transactions/" + owner).then().statusCode(200).body("paid", is(false));
        Map<String, Object> complete = Map.of("requestId", UUID.randomUUID(), "accountId", account, "date", date);
        request().body(complete).post(path(owner) + "/complete").then().statusCode(200)
                .body("closed", is(true)).body("receivedAmount", is(320.0f)).body("outstandingAmount", is(0.0f));
        request().body(complete).post(path(owner) + "/complete").then().statusCode(200);
        assertBalance("1320.00");
        assertIncomeSummary(320);
        BigDecimal realized = jdbc.queryForObject("SELECT SUM(amount) FROM transactions WHERE account_id = ? AND paid = true AND deleted_at IS NULL AND item_receipt_owner_id IS NOT NULL", BigDecimal.class, UUID.fromString(account));
        assertEquals(0, new BigDecimal("320").compareTo(realized));
        request().delete(path(owner) + "/" + firstReceipt).then().statusCode(200)
                .body("closed", is(false)).body("outstandingAmount", is(120.0f));
        request().get("/transactions/" + owner).then().statusCode(200).body("paid", is(false));
        assertBalance("1200.00");
        assertIncomeSummary(200);
    }

    @Test
    void activationRejectsPaidIncomeAndInvalidAccountRollsBack() {
        String paid = request().body(base("RECEITA", true, false)).post("/transactions").then().statusCode(200).extract().path("id");
        request().body(Map.of("enabled",true)).put(path(paid)+"/tracking").then().statusCode(400);
        assertBalance("1320.00");
        String owner=create("DESPESA",false);
        String item=request().get(path(owner)).path("items[0].id");
        request().body(Map.of("itemId",item,"requestId",UUID.randomUUID(),"accountId",UUID.randomUUID(),"amount",100,"date",date))
                .post(path(owner)).then().statusCode(404);
        request().get(path(owner)).then().statusCode(200).body("receivedAmount",is(0)).body("receipts",hasSize(0));
        assertBalance("1320.00");
    }

    @Test
    void otherUserCannotReadReceiveOrReverseAndRemainderCannotInvalidateItems() {
        String owner=request().body(base("RECEITA",false,true)).post("/transactions").then().statusCode(200).extract().path("id");
        String receipt=request().body(Map.of("requestId",UUID.randomUUID(),"accountId",account,"amount",200,"date",date))
                .post(path(owner)).then().statusCode(200).extract().path("receipts[0].id");
        Map<String,Object> changed=base("RECEITA",false,true);
        changed.put("items",List.of(Map.of("name","Ana","amount",240)));
        request().body(changed).put("/transactions/"+owner).then().statusCode(400);
        String originalToken=token;
        setup();
        request().get(path(owner)).then().statusCode(404);
        request().body(Map.of("requestId",UUID.randomUUID(),"accountId",account,"amount",20,"date",date))
                .post(path(owner)).then().statusCode(404);
        request().delete(path(owner)+"/"+receipt).then().statusCode(404);
        token=originalToken;
        request().get(path(owner)).then().statusCode(200).body("receivedAmount",is(200.0f));
    }

    @Test
    void bankInstallmentsShareOneOwnerAndExpenseClosureKeepsPaymentIndependent() {
        Map<String,Object> body=base("DESPESA",false,true);
        body.put("installments",2);
        body.put("items",List.of(Map.of("name","Ana","amount",120),Map.of("name","Bruno","amount",120)));
        String owner=request().body(body).post("/transactions").then().statusCode(200).extract().path("id");
        String child=jdbc.queryForObject("SELECT id FROM transactions WHERE parent_transaction_id=?",String.class,UUID.fromString(owner));
        var state=request().get(path(child)).then().statusCode(200).body("ownerId",is(owner)).body("amount",is(320.0f)).extract().jsonPath();
        request().body(receipt(state.getString("items[0].id"),UUID.randomUUID(),120)).post(path(child)).then().statusCode(200);
        request().body(receipt(state.getString("items[1].id"),UUID.randomUUID(),120)).post(path(owner)).then().statusCode(200);
        request().body(Map.of("requestId",UUID.randomUUID())).post(path(child)+"/complete").then().statusCode(200)
                .body("closed",is(true)).body("outstandingAmount",is(0.0f)).body("undetailedAmount",is(80.0f));
        request().get("/transactions/"+child).then().statusCode(200).body("paid",is(false)).body("itemsOwnerId",is(owner)).body("itemReceiptsClosed",is(true));
        assertBalance("1240.00");
        Map<String,Object> invalid=base("DESPESA",false,true); invalid.put("amount",320); invalid.put("installments",2);
        request().body(invalid).put("/transactions/"+child).then().statusCode(400);
        request().get(path(child)).then().statusCode(200).body("amount",is(320.0f));
    }

    @Test
    void editingRecurringOccurrenceCannotChangeFutureReceiptHistory() {
        Map<String,Object> body=base("RECEITA",false,false);
        body.put("isFixed",true);body.put("recurrenceFrequency","MONTHLY");
        String first=request().body(body).post("/transactions").then().statusCode(200).extract().path("id");
        String future=jdbc.queryForObject("SELECT id FROM transactions WHERE recurrence_rule_id=(SELECT recurrence_rule_id FROM transactions WHERE id=?) AND date>? ORDER BY date LIMIT 1",String.class,UUID.fromString(first),date);
        request().body(Map.of("enabled",true)).put(path(future)+"/tracking").then().statusCode(200);
        request().body(Map.of("requestId",UUID.randomUUID(),"accountId",account,"amount",100,"date",date))
                .post(path(future)).then().statusCode(200);
        body.put("amount",400);
        request().queryParam("operationScope","FROM_THIS_FORWARD").body(body).put("/transactions/"+first).then().statusCode(400);
        request().get(path(future)).then().statusCode(200).body("amount",is(320.0f)).body("receivedAmount",is(100.0f));
        assertEquals(0,new BigDecimal("320").compareTo(jdbc.queryForObject("SELECT amount FROM transactions WHERE id=?",BigDecimal.class,UUID.fromString(first))));
        assertBalance("1100.00");
    }

    @Test
    void cardInstallmentsResolvePurchaseAndDoNotTouchInvoiceOrLimit() {
        request().body(Map.of("name","Cartão teste","totalLimit",2000,"closeDay",10,"bestDay",15)).post("/cards").then().statusCode(200);
        var card=request().get("/cards").then().statusCode(200).extract().jsonPath();
        String cardAccount=card.getString("[0].accountId"), cardId=card.getString("[0].id");
        Map<String,Object> body=base("DESPESA",false,true);
        body.put("accountId",cardAccount);body.put("creditCardId",cardId);body.put("installments",2);
        body.put("originalAmount",300);body.put("interestAmount",20);
        body.put("items",List.of(Map.of("name","Ana","amount",120)));
        String owner=request().body(body).post("/transactions").then().statusCode(200).extract().path("id");
        String installment=jdbc.queryForObject("SELECT id FROM installment_plan WHERE purchase_id=? ORDER BY current_installment LIMIT 1",String.class,UUID.fromString(owner));
        BigDecimal limit=jdbc.queryForObject("SELECT current_limit FROM credit_cards WHERE id=?",BigDecimal.class,UUID.fromString(cardId));
        String item=request().get(path(installment)).then().statusCode(200).body("ownerId",is(owner)).extract().path("items[0].id");
        request().body(receipt(item,UUID.randomUUID(),120)).post(path(installment)).then().statusCode(200).body("netExpenseAmount",is(200.0f));
        assertEquals(0,limit.compareTo(jdbc.queryForObject("SELECT current_limit FROM credit_cards WHERE id=?",BigDecimal.class,UUID.fromString(cardId))));
        assertBalance("1120.00");
        request().queryParam("start",date-86400000L).queryParam("end",date+60L*86400000L).get("/dashboard/transaction-details")
                .then().statusCode(200).body("find { it.itemsOwnerId == '"+owner+"' }.trackItemReceipts",is(true))
                .body("find { it.itemsOwnerId == '"+owner+"' }.items[0].id",is(item));
    }

    private Map<String,Object> base(String type,boolean paid,boolean tracked) {
        return new java.util.HashMap<>(Map.of("name","Conta compartilhada","type",type,"amount",320,
            "accountId",account,"categoryId",category,"date",date,"paid",paid,"isFixed",false,"trackItemReceipts",tracked));
    }

    private void assertIncomeSummary(int amount) {
        Number actual=request().queryParam("start",date-86400000L).queryParam("end",date+86400000L).get("/dashboard/summary")
                .then().statusCode(200).extract().path("totalIncome");
        assertEquals(0,new BigDecimal(amount).compareTo(new BigDecimal(actual.toString())));
    }

    @Test
    void discountsLimitTrackingToFinalAndCompletionReversalRetainsOriginalComposition() {
        Map<String,Object> body=base("RECEITA",false,true);
        body.put("originalAmount",320);body.put("discountAmount",20);body.put("amount",300);
        body.put("items",List.of(Map.of("name","Ana","amount",320)));
        request().body(body).post("/transactions").then().statusCode(400);
        body.put("trackItemReceipts",false);
        String legacy=request().body(body).post("/transactions").then().statusCode(200).extract().path("id");
        request().body(Map.of("enabled",true)).put(path(legacy)+"/tracking").then().statusCode(400);
        body.put("trackItemReceipts",true);body.put("items",List.of(Map.of("name","Ana","amount",240)));
        String owner=request().body(body).post("/transactions").then().statusCode(200).extract().path("id");
        request().get(path(owner)).then().statusCode(200).body("detailLimit",is(300.0f)).body("undetailedAmount",is(60.0f));
        String receipt=request().body(Map.of("requestId",UUID.randomUUID(),"accountId",account,"date",date)).post(path(owner)+"/complete")
                .then().statusCode(200).body("receivedAmount",is(300.0f)).body("items[0].receivedAmount",anyOf(is(240),is(240.0f))).extract().path("receipts[0].id");
        assertBalance("1300.00");
        request().delete(path(owner)+"/"+receipt).then().statusCode(200).body("outstandingAmount",is(300.0f));
        request().get("/transactions/"+owner).then().statusCode(200).body("originalAmount",is(320.0f)).body("discountAmount",is(20.0f));
        assertBalance("1000.00");
    }

    @Test
    void migrationsCreateFreshSchemaWithRetentionForeignKeysAndAccountSnapshots() throws Exception {
        String database="migration_"+UUID.randomUUID().toString().replace("-","");
        String url;
        try(var connection=jdbc.getDataSource().getConnection();var statement=connection.createStatement()) {
            url=connection.getMetaData().getURL().replaceFirst("/[^/?]+(\\?.*)?$","/"+database);
            statement.execute("CREATE DATABASE "+database);
        }
        var result=org.flywaydb.core.Flyway.configure().dataSource(url,"test","test").locations("classpath:db/migration").load().migrate();
        assertEquals(27,result.migrationsExecuted);
        try(var connection=java.sql.DriverManager.getConnection(url,"test","test");var statement=connection.createStatement()) {
            var constraints=statement.executeQuery("SELECT count(*) FROM pg_constraint WHERE conrelid='transaction_item_receipts'::regclass AND confdeltype='n'");
            assertTrue(constraints.next());assertEquals(2,constraints.getInt(1));
            var columns=statement.executeQuery("SELECT count(*) FROM information_schema.columns WHERE table_name='transaction_item_receipts' AND column_name IN ('request_account_id','account_name')");
            assertTrue(columns.next());assertEquals(2,columns.getInt(1));
        }
    }

    @Test
    void simultaneousReceiptsCannotExceedOneItemAndGenericMutationIsRejected() throws Exception {
        String owner = create("DESPESA", false);
        String item = request().get(path(owner)).then().statusCode(200).extract().path("items[0].id");
        var executor = Executors.newFixedThreadPool(2);
        try {
            List<Callable<Integer>> calls = List.of(
                    () -> request().body(receipt(item, UUID.randomUUID(), 80)).post(path(owner)).statusCode(),
                    () -> request().body(receipt(item, UUID.randomUUID(), 80)).post(path(owner)).statusCode());
            var results = executor.invokeAll(calls);
            var statuses = List.of(results.get(0).get(), results.get(1).get());
            assertTrue(statuses.contains(200));
            assertTrue(statuses.contains(400));
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
        assertBalance("1080.00");
        String movement = request().get(path(owner)).then().statusCode(200).extract().path("receipts[0].movementId");
        request().delete("/transactions/" + movement).then().statusCode(400);
        request().get("/transactions/"+movement).then().statusCode(200).body("itemReceiptMovement",is(true)).body("itemReceiptOwnerId",is(owner));
        request().delete("/transactions/" + owner).then().statusCode(400);
    }

    private String create(String type, boolean paid) {
        return request().body(Map.of("name", "Conta compartilhada", "type", type, "amount", 320,
                        "accountId", account, "categoryId", category, "date", date,
                        "paid", paid, "isFixed", false, "trackItemReceipts", true,
                        "items", List.of(Map.of("name", "Ana", "amount", 120), Map.of("name", "Bruno", "amount", 120))))
                .post("/transactions").then().statusCode(200).extract().path("id");
    }

    @Test
    void reversalRejectsMissingLiveAccountOrMovementWithoutDebitingAnyBalance() {
        String owner=create("DESPESA",false);
        String item=request().get(path(owner)).path("items[0].id");
        String receipt=request().body(receipt(item,UUID.randomUUID(),80)).post(path(owner)).then().statusCode(200).extract().path("receipts[0].id");
        jdbc.update("UPDATE transaction_item_receipts SET account_id=NULL WHERE id=?",UUID.fromString(receipt));
        request().delete(path(owner)+"/"+receipt).then().statusCode(400);
        assertBalance("1080.00");
        jdbc.update("UPDATE transaction_item_receipts SET account_id=?,movement_id=NULL WHERE id=?",UUID.fromString(account),UUID.fromString(receipt));
        request().delete(path(owner)+"/"+receipt).then().statusCode(400);
        assertBalance("1080.00");
        request().get(path(owner)).then().statusCode(200).body("receivedAmount",is(80.0f));
    }

    @Test
    void reversedReceiptSnapshotsKeepHistoryAndIdempotencyWhenOriginalAssociationsDisappear() {
        String owner=create("DESPESA",false);
        String item=request().get(path(owner)).path("items[0].id");
        Map<String,Object> body=receipt(item,UUID.randomUUID(),80);
        var state=request().body(body).post(path(owner)).then().statusCode(200).extract().jsonPath();
        String receipt=state.getString("receipts[0].id"), movement=state.getString("receipts[0].movementId");
        request().delete(path(owner)+"/"+receipt).then().statusCode(200);
        // Mirrors SET NULL retention actions (tested separately against the actual V13 constraints).
        jdbc.update("UPDATE transaction_item_receipts SET account_id=NULL,movement_id=NULL WHERE id=?",UUID.fromString(receipt));
        jdbc.update("DELETE FROM transactions WHERE id=?",UUID.fromString(movement));
        request().get(path(owner)).then().statusCode(200).body("receipts[0].accountId",is(account)).body("receipts[0].accountName",is("Recebimentos"));
        request().body(body).post(path(owner)).then().statusCode(200).body("receipts",hasSize(1)).body("receivedAmount",is(0));
        request().delete(path(owner)+"/"+receipt).then().statusCode(200);
        assertBalance("1000.00");
    }

    private Map<String, Object> receipt(String item, UUID requestId, int amount) {
        return Map.of("itemId", item, "requestId", requestId, "accountId", account, "amount", amount, "date", date);
    }

    private String path(String owner) { return "/transactions/" + owner + "/item-receipts"; }
    private RequestSpecification request() { return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON); }
    private void assertBalance(String expected) {
        BigDecimal balance = jdbc.queryForObject("SELECT current_balance FROM accounts WHERE id = ?", BigDecimal.class, UUID.fromString(account));
        assertEquals(0, new BigDecimal(expected).compareTo(balance));
    }
}
