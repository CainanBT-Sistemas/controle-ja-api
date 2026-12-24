ALTER TABLE salary_profiles RENAME COLUMN pay_day TO first_day;
ALTER TABLE salary_profiles ADD COLUMN pay_count INTEGER NOT NULL DEFAULT 1;
ALTER TABLE salary_profiles ADD COLUMN first_day_type VARCHAR(8);
ALTER TABLE salary_profiles ADD COLUMN second_day_type VARCHAR(8);
ALTER TABLE salary_profiles ADD COLUMN second_day INTEGER;
ALTER TABLE salary_profiles ADD COLUMN advance_percent INTEGER;
ALTER TABLE salary_profiles ADD COLUMN first_amount NUMERIC(38,2);
ALTER TABLE salary_profiles ADD COLUMN second_amount NUMERIC(38,2);
ALTER TABLE salary_profiles ADD COLUMN launch_account_id UUID;
UPDATE salary_profiles SET first_day_type = 'FIXED' WHERE first_day IS NOT NULL;

ALTER TABLE salary_receipts ADD COLUMN part INTEGER NOT NULL DEFAULT 1;
ALTER TABLE salary_receipts DROP CONSTRAINT uk_salary_receipts_month;
ALTER TABLE salary_receipts ADD CONSTRAINT uk_salary_receipts_part UNIQUE (user_id, reference_month, part);

CREATE TABLE salary_entries (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL,
    reference_month VARCHAR(7) NOT NULL,
    part INTEGER NOT NULL,
    transaction_id UUID NOT NULL,
    CONSTRAINT fk_salary_entries_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT uk_salary_entries_part UNIQUE (user_id, reference_month, part)
);
