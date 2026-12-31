package com.cainanbt.softwares.controleja.services.users;

import com.cainanbt.softwares.controleja.entities.Category;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.services.AccountsService;
import com.cainanbt.softwares.controleja.services.CategoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserDefaultDataInitializerTest {

    private List<Category> saved;

    @BeforeEach
    void initializeNewUser() {
        CategoryService categoryService = mock(CategoryService.class);
        when(categoryService.save(any(Category.class))).thenAnswer(invocation -> invocation.getArgument(0));

        new UserDefaultDataInitializer(categoryService, mock(AccountsService.class)).initialize(new Users());

        ArgumentCaptor<Category> captor = ArgumentCaptor.forClass(Category.class);
        verify(categoryService, atLeastOnce()).save(captor.capture());
        saved = captor.getAllValues();
    }

    @Test
    @DisplayName("Conta nova recebe as categorias e subcategorias de despesa")
    void shouldCreateExpenseTree() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("Alimentação", "Restaurantes, Delivery, Lanches e café, Padaria");
        expected.put("Mercado", "Supermercado, Feira e hortifruti, Açougue");
        expected.put("Moradia", "Aluguel/Financiamento, Condomínio, Água, Luz, Gás, Internet, Manutenção da casa");
        expected.put("Assinaturas e Serviços", "Streaming, Celular, Apps e software");
        expected.put("Transporte", "Transporte público, App de transporte, Táxi");
        expected.put("Veículo", "Abastecimento, Manutenção, Seguro, Impostos (IPVA/Lic.), Multas, "
                + "Estacionamento/Pedágio, Estética, Peças e acessórios");
        expected.put("Saúde", "Consultas, Farmácia, Plano de saúde, Academia");
        expected.put("Educação", "Mensalidade, Cursos, Livros e material");
        expected.put("Lazer", "Cinema e eventos, Jogos, Hobbies");
        expected.put("Viagens", "Passagens, Hospedagem");
        expected.put("Vestuário", "Roupas, Calçados");
        expected.put("Beleza e Cuidados", "Salão/Barbearia, Cosméticos");
        expected.put("Pets", "Ração, Veterinário");
        expected.put("Filhos e Família", "Escola e creche, Brinquedos");
        expected.put("Presentes e Doações", "Presentes, Doações");
        expected.put("Impostos e Taxas", "Impostos, Taxas bancárias");
        expected.put("Dívidas e Financiamentos", "Empréstimos, Juros");
        expected.put("Eletrônicos", "Informática, Celulares e tablets, TV e áudio, Videogames");
        expected.put("Outros", "");

        Map<String, String> actual = new LinkedHashMap<>();
        parentsOfType("DESPESA").forEach(parent -> actual.put(parent.getName(), saved.stream()
                .filter(category -> category.getSubCategory() == parent)
                .map(Category::getName)
                .collect(Collectors.joining(", "))));

        assertEquals(expected, actual);
    }

    @Test
    @DisplayName("Conta nova recebe as categorias de receita")
    void shouldCreateIncomeCategories() {
        assertEquals(
                List.of("Salário", "Renda extra/Freelance", "Vendas", "Rendimentos", "Aluguel recebido",
                        "Reembolso", "Presente/Prêmio", "Outros"),
                parentsOfType("RECEITA").stream().map(Category::getName).toList());
    }

    @Test
    @DisplayName("Categorias padrão são marcadas como do sistema e não contam no limite do plano")
    void shouldMarkEveryCategoryAsDefault() {
        assertTrue(saved.stream().allMatch(category -> Boolean.TRUE.equals(category.getIsDefault())));
        assertTrue(saved.stream().allMatch(category ->
                category.getIsSubCategory() == (category.getSubCategory() != null)));
    }

    @Test
    @DisplayName("Categorias técnicas e ícone de Transporte são preservados")
    void shouldKeepTechnicalCategoriesAndTransportIcon() {
        assertEquals(1, parentsOfType("TRANSFERENCIA").size());
        assertEquals(1, parentsOfType("REAJUSTE_SALDO").size());
        assertEquals("directions_bus", parentsOfType("DESPESA").stream()
                .filter(category -> category.getName().equals("Transporte"))
                .findFirst().orElseThrow().getIcon());
    }

    private List<Category> parentsOfType(String type) {
        return saved.stream()
                .filter(category -> category.getCategoryType().equals(type) && category.getSubCategory() == null)
                .toList();
    }
}
