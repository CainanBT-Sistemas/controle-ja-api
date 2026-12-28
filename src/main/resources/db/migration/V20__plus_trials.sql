-- Um periodo de teste do Plus por conta. Fica fora da redefinicao de dados e sai junto com o usuario.
CREATE TABLE plus_trials (
    user_id UUID PRIMARY KEY,
    started_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    extended_at TIMESTAMPTZ,
    CONSTRAINT fk_plus_trials_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
