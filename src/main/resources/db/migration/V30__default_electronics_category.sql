-- Categoria padrao Eletronicos para as contas que ja existem.
-- Espelha UserDefaultDataInitializer. Quem ja tem categoria com o mesmo nome nao muda.
INSERT INTO category (
    id, user_id, name, category_type, icon, color,
    enabled, is_default, is_sub_category, plan_restricted, created_at
)
SELECT gen_random_uuid(), account.user_id, 'Eletrônicos', 'DESPESA', 'devices', '#5C6BC0',
       true, true, false, false,
       (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
FROM (
    SELECT DISTINCT user_id FROM category
    WHERE is_default = true AND category_type = 'TRANSFERENCIA' AND deleted_at IS NULL
) account
WHERE NOT EXISTS (
    SELECT 1
    FROM category existing
    WHERE existing.user_id = account.user_id
      AND existing.sub_category_id IS NULL
      AND existing.category_type = 'DESPESA'
      AND lower(btrim(existing.name)) = lower('Eletrônicos')
      AND existing.deleted_at IS NULL
);

INSERT INTO category (
    id, user_id, sub_category_id, name, category_type, icon, color,
    enabled, is_default, is_sub_category, plan_restricted, created_at
)
SELECT gen_random_uuid(), parent.user_id, parent.id, defaults.name, 'DESPESA',
       defaults.icon, parent.color, true, true, true, false,
       (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
FROM category parent
CROSS JOIN (VALUES
    ('Informática', 'computer'),
    ('Celulares e tablets', 'smartphone'),
    ('TV e áudio', 'tv'),
    ('Videogames', 'videogame_asset')
) AS defaults(name, icon)
WHERE parent.is_default = true
  AND parent.sub_category_id IS NULL
  AND parent.category_type = 'DESPESA'
  AND parent.name = 'Eletrônicos'
  AND parent.deleted_at IS NULL
  AND NOT EXISTS (
    SELECT 1
    FROM category child
    WHERE child.user_id = parent.user_id
      AND child.sub_category_id = parent.id
      AND lower(btrim(child.name)) = lower(defaults.name)
      AND child.deleted_at IS NULL
  );
