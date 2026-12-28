CREATE TABLE push_tokens (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token varchar(512) NOT NULL UNIQUE,
    platform varchar(16) NOT NULL CHECK (platform IN ('android')),
    created_at bigint NOT NULL,
    last_seen_at bigint NOT NULL
);

CREATE INDEX idx_push_tokens_user ON push_tokens (user_id);

CREATE TABLE push_preferences (
    user_id uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    promotions boolean NOT NULL,
    support_replies boolean NOT NULL,
    last_promotion_on date
);
