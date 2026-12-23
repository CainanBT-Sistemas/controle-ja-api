ALTER TABLE accounts ADD COLUMN is_main boolean NOT NULL DEFAULT false;

CREATE UNIQUE INDEX ux_accounts_main_per_user ON accounts (user_id) WHERE is_main AND deleted_at IS NULL;
