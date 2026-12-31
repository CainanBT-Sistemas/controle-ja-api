package com.cainanbt.softwares.controleja.services.users;

import java.util.concurrent.atomic.AtomicLong;
import com.cainanbt.softwares.controleja.entities.Accounts;
import com.cainanbt.softwares.controleja.entities.Category;
import com.cainanbt.softwares.controleja.entities.Users;
import com.cainanbt.softwares.controleja.enums.AccountType;
import com.cainanbt.softwares.controleja.enums.TransactionType;
import com.cainanbt.softwares.controleja.services.AccountsService;
import com.cainanbt.softwares.controleja.services.CategoryService;
import com.cainanbt.softwares.controleja.utils.DateUtils;
import com.cainanbt.softwares.controleja.utils.ID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Centraliza a criacao dos dados padrao que todo usuario precisa ao entrar no sistema.
 */
@Component
@RequiredArgsConstructor
public class UserDefaultDataInitializer {

    private final CategoryService categoryService;
    private final AccountsService accountsService;

    /**
     * Cria carteira padrao e arvore inicial de categorias para um usuario novo ou reinicializado.
     */
    public void initialize(Users user) {
        long now = DateUtils.getEpochNow();
        createDefaultWallet(user, now);
        createDefaultCategories(user, new AtomicLong(now));
    }

    /**
     * Cria a conta carteira padrao usada como primeira conta operacional do usuario.
     */
    private void createDefaultWallet(Users user, long now) {
        Accounts wallet = Accounts.builder()
                .id(ID.generate())
                .name("Minha Carteira")
                .type(AccountType.WALLET)
                .institution("")
                .currency("BRL")
                .currentBalance(BigDecimal.ZERO)
                .initialBalance(BigDecimal.ZERO)
                .calculateBalance(true)
                .enabled(true)
                .icon("account_balance_wallet")
                .color("#42A5F5")
                .isDefault(true)
                .user(user)
                .createdAt(now)
                .build();
        accountsService.save(wallet);
    }

    /**
     * Cria as categorias padrao, incluindo a arvore veicular obrigatoria.
     */
    private void createDefaultCategories(Users user, AtomicLong now) {
        createExpenseGroup(user, "Alimentação", "restaurant", "#FFCA28", now,
                "Restaurantes", "local_dining",
                "Delivery", "delivery_dining",
                "Lanches e café", "local_cafe",
                "Padaria", "bakery_dining");
        createExpenseGroup(user, "Mercado", "shopping_cart", "#FFA726", now,
                "Supermercado", "local_grocery_store",
                "Feira e hortifruti", "eco",
                "Açougue", "kebab_dining");
        createExpenseGroup(user, "Moradia", "home", "#FF5252", now,
                "Aluguel/Financiamento", "house",
                "Condomínio", "apartment",
                "Água", "water_drop",
                "Luz", "bolt",
                "Gás", "local_fire_department",
                "Internet", "wifi",
                "Manutenção da casa", "handyman");
        createExpenseGroup(user, "Assinaturas e Serviços", "subscriptions", "#8D6E63", now,
                "Streaming", "live_tv",
                "Celular", "smartphone",
                "Apps e software", "apps");
        createExpenseGroup(user, "Transporte", "directions_bus", "#42A5F5", now,
                "Transporte público", "directions_subway",
                "App de transporte", "hail",
                "Táxi", "local_taxi");
        createExpenseGroup(user, "Saúde", "medical_services", "#66BB6A", now,
                "Consultas", "medical_information",
                "Farmácia", "local_pharmacy",
                "Plano de saúde", "health_and_safety",
                "Academia", "fitness_center");
        createExpenseGroup(user, "Educação", "school", "#EC407A", now,
                "Mensalidade", "payments",
                "Cursos", "cast_for_education",
                "Livros e material", "menu_book");
        createExpenseGroup(user, "Lazer", "sports_esports", "#AB47BC", now,
                "Cinema e eventos", "movie",
                "Jogos", "videogame_asset",
                "Hobbies", "palette");
        createExpenseGroup(user, "Viagens", "flight", "#29B6F6", now,
                "Passagens", "airplane_ticket",
                "Hospedagem", "hotel");
        createExpenseGroup(user, "Vestuário", "checkroom", "#26A69A", now,
                "Roupas", "dry_cleaning",
                "Calçados", "ice_skating");
        createExpenseGroup(user, "Beleza e Cuidados", "spa", "#F06292", now,
                "Salão/Barbearia", "content_cut",
                "Cosméticos", "face_retouching_natural");
        createExpenseGroup(user, "Pets", "pets", "#795548", now,
                "Ração", "set_meal",
                "Veterinário", "medical_services");
        createExpenseGroup(user, "Filhos e Família", "family_restroom", "#FF7043", now,
                "Escola e creche", "child_care",
                "Brinquedos", "toys");
        createExpenseGroup(user, "Presentes e Doações", "card_giftcard", "#EF5350", now,
                "Presentes", "redeem",
                "Doações", "volunteer_activism");
        createExpenseGroup(user, "Impostos e Taxas", "receipt_long", "#78909C", now,
                "Impostos", "receipt",
                "Taxas bancárias", "account_balance");
        createExpenseGroup(user, "Dívidas e Financiamentos", "money_off", "#D32F2F", now,
                "Empréstimos", "request_quote",
                "Juros", "percent");
        createExpenseGroup(user, "Eletrônicos", "devices", "#5C6BC0", now,
                "Informática", "computer",
                "Celulares e tablets", "smartphone",
                "TV e áudio", "tv",
                "Videogames", "videogame_asset");
        createExpenseGroup(user, "Outros", "category", "#BDBDBD", now);

        Category vehicle = createDefaultCategory(user, "Veículo", TransactionType.DESPESA.name(), "directions_car", "#3F51B5", now, null);
        createDefaultCategory(user, "Abastecimento", TransactionType.DESPESA.name(), "local_gas_station", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Manutenção", TransactionType.DESPESA.name(), "build", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Seguro", TransactionType.DESPESA.name(), "health_and_safety", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Impostos (IPVA/Lic.)", TransactionType.DESPESA.name(), "receipt", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Multas", TransactionType.DESPESA.name(), "gavel", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Estacionamento/Pedágio", TransactionType.DESPESA.name(), "toll", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Estética", TransactionType.DESPESA.name(), "local_car_wash", "#3F51B5", now, vehicle);
        createDefaultCategory(user, "Peças e acessórios", TransactionType.DESPESA.name(), "build", "#3F51B5", now, vehicle);

        createDefaultCategory(user, "Reajuste de Saldo", TransactionType.REAJUSTE_SALDO.name(), "sync", "#9E9E9E", now, null);
        createDefaultCategory(user, "Transferência", TransactionType.TRANSFERENCIA.name(), "sync", "#9E9E9E", now, null);
        createIncomeCategory(user, "Salário", "attach_money", "#00E676", now);
        createIncomeCategory(user, "Renda extra/Freelance", "work", "#26C6DA", now);
        createIncomeCategory(user, "Vendas", "sell", "#FFA726", now);
        createIncomeCategory(user, "Rendimentos", "trending_up", "#2979FF", now);
        createIncomeCategory(user, "Aluguel recebido", "real_estate_agent", "#8D6E63", now);
        createIncomeCategory(user, "Reembolso", "assignment_return", "#AB47BC", now);
        createIncomeCategory(user, "Presente/Prêmio", "emoji_events", "#FFCA28", now);
        createIncomeCategory(user, "Outros", "category", "#BDBDBD", now);
    }

    /**
     * Cria uma categoria de despesa e suas subcategorias, informadas em pares nome/icone.
     */
    private void createExpenseGroup(Users user, String name, String icon, String color, AtomicLong now, String... children) {
        Category parent = createDefaultCategory(user, name, TransactionType.DESPESA.name(), icon, color, now, null);
        for (int i = 0; i < children.length; i += 2) {
            createDefaultCategory(user, children[i], TransactionType.DESPESA.name(), children[i + 1], color, now, parent);
        }
    }

    private void createIncomeCategory(Users user, String name, String icon, String color, AtomicLong now) {
        createDefaultCategory(user, name, TransactionType.RECEITA.name(), icon, color, now, null);
    }

    /**
     * Persiste uma categoria padrao mantendo o relacionamento com a categoria pai quando existir.
     */
    private Category createDefaultCategory(Users user, String name, String type, String icon, String color, AtomicLong now, Category parentCategory) {
        return categoryService.save(Category.builder()
                .id(ID.generate())
                .name(name)
                .categoryType(type)
                .enabled(true)
                .isSubCategory(parentCategory != null)
                .isDefault(true)
                .icon(icon)
                .color(color)
                .user(user)
                // 1 ms por item preserva a ordem de criação na listagem.
                .createdAt(now.getAndIncrement())
                .subCategory(parentCategory)
                .build());
    }
}
