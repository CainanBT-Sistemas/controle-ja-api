-- CAT-005: leva as categorias padrao novas para as contas que ja existem.
-- Espelha UserDefaultDataInitializer. Categorias criadas pelo usuario nao sao alteradas.

-- Renomeia no proprio registro para manter os lancamentos vinculados.
UPDATE category
SET name = 'Assinaturas e Serviços', icon = 'subscriptions',
    updated_at = (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
WHERE is_default = true AND sub_category_id IS NULL
  AND category_type = 'DESPESA' AND name = 'Contas Fixas';

UPDATE category
SET name = 'Rendimentos',
    updated_at = (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
WHERE is_default = true AND sub_category_id IS NULL
  AND category_type = 'RECEITA' AND name = 'Investimentos';

UPDATE category
SET icon = 'directions_bus',
    updated_at = (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
WHERE is_default = true AND sub_category_id IS NULL
  AND category_type = 'DESPESA' AND name = 'Transporte' AND icon = 'directions_car';

UPDATE category
SET icon = 'wifi',
    updated_at = (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
WHERE is_default = true AND sub_category_id IS NOT NULL
  AND category_type = 'DESPESA' AND name = 'Internet' AND icon = 'electrical_services';

-- Categorias principais que faltam, so para contas que ja receberam os dados padrao.
INSERT INTO category (
    id, user_id, name, category_type, icon, color,
    enabled, is_default, is_sub_category, plan_restricted, created_at
)
SELECT gen_random_uuid(), account.user_id, defaults.name, defaults.category_type,
       defaults.icon, defaults.color, true, true, false, false,
       (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
FROM (
    SELECT DISTINCT user_id FROM category
    WHERE is_default = true AND category_type = 'TRANSFERENCIA' AND deleted_at IS NULL
) account
CROSS JOIN (VALUES
    ('DESPESA', 'Alimentação', 'restaurant', '#FFCA28'),
    ('DESPESA', 'Mercado', 'shopping_cart', '#FFA726'),
    ('DESPESA', 'Moradia', 'home', '#FF5252'),
    ('DESPESA', 'Assinaturas e Serviços', 'subscriptions', '#8D6E63'),
    ('DESPESA', 'Transporte', 'directions_bus', '#42A5F5'),
    ('DESPESA', 'Veículo', 'directions_car', '#3F51B5'),
    ('DESPESA', 'Saúde', 'medical_services', '#66BB6A'),
    ('DESPESA', 'Educação', 'school', '#EC407A'),
    ('DESPESA', 'Lazer', 'sports_esports', '#AB47BC'),
    ('DESPESA', 'Viagens', 'flight', '#29B6F6'),
    ('DESPESA', 'Vestuário', 'checkroom', '#26A69A'),
    ('DESPESA', 'Beleza e Cuidados', 'spa', '#F06292'),
    ('DESPESA', 'Pets', 'pets', '#795548'),
    ('DESPESA', 'Filhos e Família', 'family_restroom', '#FF7043'),
    ('DESPESA', 'Presentes e Doações', 'card_giftcard', '#EF5350'),
    ('DESPESA', 'Impostos e Taxas', 'receipt_long', '#78909C'),
    ('DESPESA', 'Dívidas e Financiamentos', 'money_off', '#D32F2F'),
    ('DESPESA', 'Outros', 'category', '#BDBDBD'),
    ('RECEITA', 'Salário', 'attach_money', '#00E676'),
    ('RECEITA', 'Renda extra/Freelance', 'work', '#26C6DA'),
    ('RECEITA', 'Vendas', 'sell', '#FFA726'),
    ('RECEITA', 'Rendimentos', 'trending_up', '#2979FF'),
    ('RECEITA', 'Aluguel recebido', 'real_estate_agent', '#8D6E63'),
    ('RECEITA', 'Reembolso', 'assignment_return', '#AB47BC'),
    ('RECEITA', 'Presente/Prêmio', 'emoji_events', '#FFCA28'),
    ('RECEITA', 'Outros', 'category', '#BDBDBD')
) AS defaults(category_type, name, icon, color)
WHERE NOT EXISTS (
    SELECT 1
    FROM category existing
    WHERE existing.user_id = account.user_id
      AND existing.sub_category_id IS NULL
      AND existing.category_type = defaults.category_type
      AND lower(btrim(existing.name)) = lower(defaults.name)
      AND existing.deleted_at IS NULL
);

-- Subcategorias que faltam, somente sob categorias principais do sistema.
INSERT INTO category (
    id, user_id, sub_category_id, name, category_type, icon, color,
    enabled, is_default, is_sub_category, plan_restricted, created_at
)
SELECT gen_random_uuid(), parent.user_id, parent.id, defaults.name, 'DESPESA',
       defaults.icon, parent.color, true, true, true, false,
       (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
FROM category parent
JOIN (VALUES
    ('Alimentação', 'Restaurantes', 'local_dining'),
    ('Alimentação', 'Delivery', 'delivery_dining'),
    ('Alimentação', 'Lanches e café', 'local_cafe'),
    ('Alimentação', 'Padaria', 'bakery_dining'),
    ('Mercado', 'Supermercado', 'local_grocery_store'),
    ('Mercado', 'Feira e hortifruti', 'eco'),
    ('Mercado', 'Açougue', 'kebab_dining'),
    ('Moradia', 'Aluguel/Financiamento', 'house'),
    ('Moradia', 'Condomínio', 'apartment'),
    ('Moradia', 'Água', 'water_drop'),
    ('Moradia', 'Luz', 'bolt'),
    ('Moradia', 'Gás', 'local_fire_department'),
    ('Moradia', 'Internet', 'wifi'),
    ('Moradia', 'Manutenção da casa', 'handyman'),
    ('Assinaturas e Serviços', 'Streaming', 'live_tv'),
    ('Assinaturas e Serviços', 'Celular', 'smartphone'),
    ('Assinaturas e Serviços', 'Apps e software', 'apps'),
    ('Transporte', 'Transporte público', 'directions_subway'),
    ('Transporte', 'App de transporte', 'hail'),
    ('Transporte', 'Táxi', 'local_taxi'),
    ('Veículo', 'Abastecimento', 'local_gas_station'),
    ('Veículo', 'Manutenção', 'build'),
    ('Veículo', 'Seguro', 'health_and_safety'),
    ('Veículo', 'Impostos (IPVA/Lic.)', 'receipt'),
    ('Veículo', 'Multas', 'gavel'),
    ('Veículo', 'Estacionamento/Pedágio', 'toll'),
    ('Veículo', 'Estética', 'local_car_wash'),
    ('Veículo', 'Peças e acessórios', 'build'),
    ('Saúde', 'Consultas', 'medical_information'),
    ('Saúde', 'Farmácia', 'local_pharmacy'),
    ('Saúde', 'Plano de saúde', 'health_and_safety'),
    ('Saúde', 'Academia', 'fitness_center'),
    ('Educação', 'Mensalidade', 'payments'),
    ('Educação', 'Cursos', 'cast_for_education'),
    ('Educação', 'Livros e material', 'menu_book'),
    ('Lazer', 'Cinema e eventos', 'movie'),
    ('Lazer', 'Jogos', 'videogame_asset'),
    ('Lazer', 'Hobbies', 'palette'),
    ('Viagens', 'Passagens', 'airplane_ticket'),
    ('Viagens', 'Hospedagem', 'hotel'),
    ('Vestuário', 'Roupas', 'dry_cleaning'),
    ('Vestuário', 'Calçados', 'ice_skating'),
    ('Beleza e Cuidados', 'Salão/Barbearia', 'content_cut'),
    ('Beleza e Cuidados', 'Cosméticos', 'face_retouching_natural'),
    ('Pets', 'Ração', 'set_meal'),
    ('Pets', 'Veterinário', 'medical_services'),
    ('Filhos e Família', 'Escola e creche', 'child_care'),
    ('Filhos e Família', 'Brinquedos', 'toys'),
    ('Presentes e Doações', 'Presentes', 'redeem'),
    ('Presentes e Doações', 'Doações', 'volunteer_activism'),
    ('Impostos e Taxas', 'Impostos', 'receipt'),
    ('Impostos e Taxas', 'Taxas bancárias', 'account_balance'),
    ('Dívidas e Financiamentos', 'Empréstimos', 'request_quote'),
    ('Dívidas e Financiamentos', 'Juros', 'percent')
) AS defaults(parent_name, name, icon)
    ON lower(btrim(parent.name)) = lower(defaults.parent_name)
WHERE parent.is_default = true
  AND parent.sub_category_id IS NULL
  AND parent.category_type = 'DESPESA'
  AND parent.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1
    FROM category child
    WHERE child.user_id = parent.user_id
      AND child.sub_category_id = parent.id
      AND lower(btrim(child.name)) = lower(defaults.name)
      AND child.deleted_at IS NULL
  );
