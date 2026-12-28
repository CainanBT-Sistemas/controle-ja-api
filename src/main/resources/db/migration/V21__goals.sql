CREATE TABLE goals (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    type VARCHAR(20) NOT NULL,
    category_id UUID,
    account_id UUID,
    name VARCHAR(100),
    target_amount NUMERIC(38,2) NOT NULL,
    target_date DATE,
    emergency_reserve BOOLEAN NOT NULL DEFAULT FALSE,
    created_at BIGINT NOT NULL,
    updated_at BIGINT,
    CONSTRAINT fk_goals_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_goals_category FOREIGN KEY (category_id) REFERENCES category(id) ON DELETE CASCADE,
    CONSTRAINT fk_goals_account FOREIGN KEY (account_id) REFERENCES accounts(id) ON DELETE CASCADE,
    CONSTRAINT ck_goals_target CHECK (target_amount > 0),
    CONSTRAINT ck_goals_type CHECK (
        (type = 'SPENDING_LIMIT' AND category_id IS NOT NULL AND account_id IS NULL AND NOT emergency_reserve)
        OR (type = 'SAVINGS' AND account_id IS NOT NULL AND category_id IS NULL)),
    CONSTRAINT uk_goals_user_category UNIQUE (user_id, category_id),
    CONSTRAINT uk_goals_account UNIQUE (account_id)
);
CREATE UNIQUE INDEX uk_goals_emergency_reserve ON goals (user_id) WHERE emergency_reserve;

CREATE TABLE goal_settings (
    user_id UUID PRIMARY KEY,
    net_salary NUMERIC(38,2),
    alerts_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT fk_goal_settings_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE goal_alerts (
    goal_id UUID NOT NULL,
    month VARCHAR(7) NOT NULL,
    threshold VARCHAR(10) NOT NULL,
    PRIMARY KEY (goal_id, month, threshold),
    CONSTRAINT fk_goal_alerts_goal FOREIGN KEY (goal_id) REFERENCES goals(id) ON DELETE CASCADE
);
