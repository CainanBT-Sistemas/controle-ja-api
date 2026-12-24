CREATE TABLE salary_profiles (
    user_id UUID PRIMARY KEY,
    fixed_salary BOOLEAN NOT NULL,
    gross_salary NUMERIC(38,2),
    dependents INTEGER NOT NULL DEFAULT 0,
    pay_day INTEGER,
    updated_at BIGINT NOT NULL,
    CONSTRAINT fk_salary_profiles_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE TABLE salary_deductions (
    user_id UUID NOT NULL,
    position INTEGER NOT NULL,
    name VARCHAR(40) NOT NULL,
    amount NUMERIC(38,2) NOT NULL,
    PRIMARY KEY (user_id, position),
    CONSTRAINT fk_salary_deductions_profile FOREIGN KEY (user_id) REFERENCES salary_profiles(user_id) ON DELETE CASCADE
);

CREATE TABLE salary_receipts (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    reference_month VARCHAR(7) NOT NULL,
    expected_amount NUMERIC(38,2) NOT NULL,
    received_amount NUMERIC(38,2) NOT NULL,
    CONSTRAINT fk_salary_receipts_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT uk_salary_receipts_month UNIQUE (user_id, reference_month)
);
