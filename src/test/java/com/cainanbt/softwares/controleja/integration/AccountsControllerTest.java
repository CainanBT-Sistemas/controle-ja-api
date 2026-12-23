package com.cainanbt.softwares.controleja.integration;

import static org.hamcrest.Matchers.contains;
import java.util.Map;
import java.util.List;
import io.restassured.response.ValidatableResponse;
import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.AccountDTO;
import com.cainanbt.softwares.controleja.dtos.CategoryDTO;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.TransactionDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import io.restassured.http.ContentType;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;

@Slf4j
public class AccountsControllerTest extends BaseTest {

    private String token;

    @BeforeEach
    void setupUser() {
        log.info("Starting AccountsControllerTest");
        String unique = UUID.randomUUID().toString().substring(0, 8);
        String email = "owner_" + unique + "@bank.com";
        InsertUpdateUserDTO user = new InsertUpdateUserDTO();
        user.setUsername("account_owner_" + unique);
        user.setEmail(email);
        user.setPassword("123456");
        given().contentType(ContentType.JSON).body(user).post("/users/register").then().statusCode(200);
        verifyEmail(user.getEmail());

        UserLoginDTO login = UserLoginDTO.builder().email(email).password("123456").build();
        token = given().contentType(ContentType.JSON).body(login).post("/auth").then().extract().path("tokens.accessToken");
    }

    @Test
    @DisplayName("Deve fazer o CRUD completo de Conta (Wallet) com sucesso")
    void shouldPerformFullAccountCRUD() {
        // 1. CREATE
        AccountDTO account = new AccountDTO();
        account.setName("Carteira Principal");
        account.setType(AccountType.WALLET);
        account.setInitialBalance(BigDecimal.ZERO);
        account.setInstitution("N/A");
        account.setCalculateBalance(false);

        String accountId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(200)
                .body("id", notNullValue())
                .body("calculateBalance", is(false))
                .extract().path("id");

        // 2. READ (List)
        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts")
                .then().statusCode(200)
                .body("$", hasSize(greaterThanOrEqualTo(1)));

        // 3. READ (By ID)
        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts/" + accountId)
                .then().statusCode(200)
                .body("name", is("Carteira Principal"));

        // 4. UPDATE
        account.setName("Carteira Alterada");
        account.setCalculateBalance(true);
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().put("/accounts/" + accountId)
                .then().statusCode(200)
                .body("name", is("Carteira Alterada"))
                .body("calculateBalance", is(true));

        // 5. DELETE
        given().header("Authorization", "Bearer " + token)
                .when().delete("/accounts/" + accountId)
                .then().statusCode(200)
                .body("message", is("Registro excluído com sucesso."));
    }

    @Test
    @DisplayName("Não deve permitir consultar conta de outro usuário")
    void shouldNotAllowAccessToAccountFromAnotherUser() {
        AccountDTO account = new AccountDTO();
        account.setName("Conta Privada");
        account.setType(AccountType.BANK);
        account.setInitialBalance(new BigDecimal("300.00"));
        account.setInstitution("Banco");

        String accountId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(200)
                .extract().path("id");

        InsertUpdateUserDTO otherUser = new InsertUpdateUserDTO();
        otherUser.setUsername("account_intruder");
        otherUser.setEmail("intruder@bank.com");
        otherUser.setPassword("123456");
        given().contentType(ContentType.JSON).body(otherUser).post("/users/register");
        verifyEmail(otherUser.getEmail());

        UserLoginDTO otherLogin = UserLoginDTO.builder().email("intruder@bank.com").password("123456").build();
        String otherToken = given().contentType(ContentType.JSON).body(otherLogin).post("/auth").then().extract().path("tokens.accessToken");

        given().header("Authorization", "Bearer " + otherToken)
                .when().get("/accounts/" + accountId)
                .then().statusCode(400)
                .body("message", is("Conta inválida (Não pertence ao usuário)."));
    }

    @Test
    @DisplayName("Não deve criar conta duplicada com mesmo nome e tipo")
    void shouldNotCreateDuplicatedAccountWithSameNameAndType() {
        AccountDTO account = new AccountDTO();
        account.setName("Conta Duplicada");
        account.setType(AccountType.WALLET);
        account.setInitialBalance(new BigDecimal("10.00"));
        account.setInstitution("");

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(400)
                .body("message", is("Este nome de conta já esta cadastrada"));
    }

    @Test
    @DisplayName("Nao deve excluir conta com saldo diferente de zero")
    void shouldBlockDeletingAccountWithNonZeroBalance() {
        AccountDTO account = new AccountDTO();
        account.setName("Conta com Saldo");
        account.setType(AccountType.BANK);
        account.setInitialBalance(new BigDecimal("50.00"));
        account.setInstitution("Banco");

        String accountId = given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(200)
                .extract().path("id");

        given().header("Authorization", "Bearer " + token)
                .when().delete("/accounts/" + accountId)
                .then().statusCode(400)
                .body("message", is("Nao e possivel excluir esta conta porque existem lancamentos, saldo ou vinculos financeiros ativos. Resolva os vinculos antes de excluir."));

        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts/" + accountId)
                .then().statusCode(200)
                .body("id", is(accountId));
    }

    @Test
    @DisplayName("Nao deve excluir conta com lancamento ativo")
    void shouldBlockDeletingAccountWithActiveTransaction() {
        String accountId = createZeroBalanceAccount("Conta com Lancamento");
        String categoryId = createCategory("Despesa Conta");

        TransactionDTO transaction = new TransactionDTO();
        transaction.setName("Compra vinculada");
        transaction.setType(TransactionType.DESPESA);
        transaction.setAmount(new BigDecimal("20.00"));
        transaction.setDate(LocalDateTime.now().toInstant(ZoneOffset.UTC).toEpochMilli());
        transaction.setAccountId(java.util.UUID.fromString(accountId));
        transaction.setCategoryId(java.util.UUID.fromString(categoryId));
        transaction.setPaid(false);
        transaction.setIsFixed(false);

        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(transaction)
                .when().post("/transactions")
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .when().delete("/accounts/" + accountId)
                .then().statusCode(400)
                .body("message", is("Nao e possivel excluir esta conta porque existem lancamentos, saldo ou vinculos financeiros ativos. Resolva os vinculos antes de excluir."));

        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts/" + accountId)
                .then().statusCode(200)
                .body("id", is(accountId));
    }

    private String createZeroBalanceAccount(String name) {
        AccountDTO account = new AccountDTO();
        account.setName(name);
        account.setType(AccountType.WALLET);
        account.setInitialBalance(BigDecimal.ZERO);
        account.setInstitution("");

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(200)
                .extract().path("id");
    }

    private String createCategory(String name) {
        CategoryDTO category = new CategoryDTO();
        category.setName(name);
        category.setCategoryType("DESPESA");

        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(category)
                .when().post("/categories")
                .then().statusCode(200)
                .extract().path("id");
    }

    @Test
    @DisplayName("Conta principal vem primeiro e as demais por saldo; só existe uma principal")
    void shouldListMainAccountFirstAndOthersByBalance() {
        // O plano gratuito aceita 3 contas: a Carteira do cadastro e mais duas.
        String main = createBank("Do dia a dia", "50.00", true);
        String big = createBank("Grande", "900.00", false);

        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts")
                .then().statusCode(200)
                .body("[0].id", is(main))
                .body("[0].isMain", is(true))
                .body("[1].id", is(big));

        AccountDTO change = new AccountDTO();
        change.setName("Grande");
        change.setType(AccountType.BANK);
        change.setInitialBalance(new BigDecimal("900.00"));
        change.setIsMain(true);
        given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(change)
                .when().put("/accounts/" + big)
                .then().statusCode(200);

        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts")
                .then().statusCode(200)
                .body("[0].id", is(big))
                .body("findAll { it.isMain }", hasSize(1));
    }

    @Test
    @DisplayName("Usuário escolhe a ordem de contas, cartões e metas; a principal continua primeiro")
    void shouldKeepUserChosenOrder() {
        String main = createBank("Do dia a dia", "50.00", true);
        String big = createBank("Grande", "900.00", false);
        String wallet = given().header("Authorization", "Bearer " + token)
                .when().get("/accounts").then().statusCode(200)
                .extract().path("find { it.id != '" + main + "' && it.id != '" + big + "' }.id");

        order("/accounts/order", List.of(wallet, big)).statusCode(204);
        given().header("Authorization", "Bearer " + token)
                .when().get("/accounts")
                .then().statusCode(200)
                .body("id", contains(main, wallet, big));

        String first = createCard("Primeiro");
        String second = createCard("Segundo");
        order("/cards/order", List.of(second, first)).statusCode(204);
        given().header("Authorization", "Bearer " + token)
                .when().get("/cards").then().statusCode(200)
                .body("id", contains(second, first));

        String older = createGoal("Mercado");
        String newer = createGoal("Lazer");
        order("/goals/order", List.of(newer, older)).statusCode(204);
        given().header("Authorization", "Bearer " + token)
                .when().get("/goals").then().statusCode(200)
                .body("id", contains(newer, older))
                .body("sortOrder", contains(0, 1));

        order("/cards/order", List.of(second, UUID.randomUUID().toString())).statusCode(400);
        order("/cards/order", List.of(second, second)).statusCode(400);
        order("/goals/order", List.of()).statusCode(400);
    }

    private ValidatableResponse order(String path, List<String> ids) {
        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(Map.of("ids", ids))
                .when().put(path).then();
    }

    private String createCard(String name) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("name", name, "totalLimit", 100, "closeDay", 10, "bestDay", 11))
                .when().post("/cards").then().statusCode(200).extract().path("id");
    }

    private String createGoal(String name) {
        String category = given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("name", name, "categoryType", "DESPESA"))
                .when().post("/categories").then().statusCode(200).extract().path("id");
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON)
                .body(Map.of("type", "SPENDING_LIMIT", "categoryId", category, "targetAmount", 1000))
                .when().post("/goals").then().statusCode(200).extract().path("id");
    }

    private String createBank(String name, String balance, boolean main) {
        AccountDTO account = new AccountDTO();
        account.setName(name);
        account.setType(AccountType.BANK);
        account.setInitialBalance(new BigDecimal(balance));
        account.setInstitution("Banco");
        account.setIsMain(main);
        return given().header("Authorization", "Bearer " + token)
                .contentType(ContentType.JSON).body(account)
                .when().post("/accounts")
                .then().statusCode(200)
                .extract().path("id");
    }
}
