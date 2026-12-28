package com.cainanbt.softwares.controleja.integration;

import com.cainanbt.softwares.controleja.config.BaseTest;
import com.cainanbt.softwares.controleja.dtos.AccountDTO;
import com.cainanbt.softwares.controleja.dtos.CategoryDTO;
import com.cainanbt.softwares.controleja.dtos.CreditCardDTO;
import com.cainanbt.softwares.controleja.dtos.InsertUpdateUserDTO;
import com.cainanbt.softwares.controleja.dtos.UserLoginDTO;
import com.cainanbt.softwares.controleja.dtos.VehicleDTO;
import com.cainanbt.softwares.controleja.enums.AccountType;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ListOrderIntegrationTest extends BaseTest {

    @Autowired
    private JdbcTemplate jdbc;

    private String token;

    @BeforeEach
    void setup() {
        String email = "order_" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
        InsertUpdateUserDTO user = new InsertUpdateUserDTO();
        user.setUsername("Ordem");
        user.setEmail(email);
        user.setPassword("123456");
        given().contentType(ContentType.JSON).body(user).post("/users/register").then().statusCode(200);
        verifyEmail(email);
        jdbc.update("UPDATE users SET plan = 'PLUS' WHERE email = ?", email);
        token = given().contentType(ContentType.JSON)
                .body(UserLoginDTO.builder().email(email).password("123456").build())
                .post("/auth").then().statusCode(200).extract().path("tokens.accessToken");
    }

    @Test
    @DisplayName("Categorias padrao e novas saem na ordem de criacao, mesmo apos atualizacao")
    void shouldListCategoriesInCreationOrder() {
        List<String> defaults = names("/categories");
        assertEquals(List.of("Alimentação", "Restaurantes", "Delivery", "Lanches e café", "Padaria", "Mercado"),
                defaults.subList(0, 6));

        List<String> ids = new ArrayList<>();
        for (String name : List.of("A", "B", "C")) {
            ids.add(create("/categories", category(name)));
        }
        update("/categories/" + ids.get(0), category("A"));

        List<String> expected = new ArrayList<>(defaults);
        expected.addAll(List.of("A", "B", "C"));
        assertEquals(expected, names("/categories"));
    }

    @Test
    @DisplayName("Cartoes e veiculos saem na ordem de criacao; contas, da mais nova para a mais antiga")
    void shouldListCardsVehiclesAndAccountsInStableOrder() {
        List<String> cards = new ArrayList<>();
        List<String> vehicles = new ArrayList<>();
        List<String> accounts = new ArrayList<>();
        for (String name : List.of("A", "B")) {
            cards.add(create("/cards", card(name)));
            vehicles.add(create("/vehicles", vehicle(name)));
            accounts.add(create("/accounts", account(name)));
        }
        update("/cards/" + cards.get(0), card("A"));
        update("/vehicles/" + vehicles.get(0), vehicle("A"));
        update("/accounts/" + accounts.get(0), account("A"));

        assertEquals(List.of("A", "B"), names("/cards"));
        assertEquals(List.of("A", "B"), names("/vehicles"));
        assertEquals(List.of("B", "A", "Minha Carteira"), names("/accounts"));
    }

    private CategoryDTO category(String name) {
        CategoryDTO dto = new CategoryDTO();
        dto.setName(name);
        dto.setCategoryType("DESPESA");
        return dto;
    }

    private CreditCardDTO card(String name) {
        CreditCardDTO dto = new CreditCardDTO();
        dto.setName(name);
        dto.setTotalLimit(new BigDecimal("1000.00"));
        dto.setCloseDay(28);
        dto.setBestDay(5);
        return dto;
    }

    private VehicleDTO vehicle(String name) {
        VehicleDTO dto = new VehicleDTO();
        dto.setName(name);
        dto.setBrand("Marca");
        dto.setModel("Modelo");
        dto.setYear(2024);
        dto.setCurrentOdometer(new BigDecimal("1000.0"));
        return dto;
    }

    private AccountDTO account(String name) {
        AccountDTO dto = new AccountDTO();
        dto.setName(name);
        dto.setType(AccountType.BANK);
        dto.setInitialBalance(BigDecimal.ZERO);
        return dto;
    }

    private String create(String path, Object body) {
        return given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON).body(body)
                .post(path).then().statusCode(200).extract().path("id");
    }

    private void update(String path, Object body) {
        given().header("Authorization", "Bearer " + token).contentType(ContentType.JSON).body(body)
                .put(path).then().statusCode(200);
    }

    private List<String> names(String path) {
        return given().header("Authorization", "Bearer " + token)
                .get(path).then().statusCode(200).extract().jsonPath().getList("name");
    }
}
