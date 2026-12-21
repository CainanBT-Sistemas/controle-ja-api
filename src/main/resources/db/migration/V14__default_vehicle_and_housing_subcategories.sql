INSERT INTO category (
    id, user_id, sub_category_id, name, category_type, icon, color,
    enabled, is_default, is_sub_category, plan_restricted, created_at
)
SELECT gen_random_uuid(), parent.user_id, parent.id, defaults.name, 'DESPESA',
       defaults.icon, defaults.color, true, true, true, false,
       (extract(epoch FROM CURRENT_TIMESTAMP) * 1000)::bigint
FROM category parent
JOIN (VALUES
    ('moradia', 'Água', 'water_drop', '#FF5252'),
    ('moradia', 'Luz', 'bolt', '#FF5252'),
    ('moradia', 'Internet', 'electrical_services', '#FF5252'),
    ('veículo', 'Peças e acessórios', 'build', '#3F51B5')
) AS defaults(parent_name, name, icon, color)
    ON lower(btrim(parent.name)) = defaults.parent_name
WHERE parent.is_default = true
  AND parent.is_sub_category = false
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
