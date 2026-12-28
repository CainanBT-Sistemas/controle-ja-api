ALTER TABLE vehicles ADD COLUMN default_account_id UUID;
ALTER TABLE vehicles ADD COLUMN default_card_id UUID;
ALTER TABLE vehicles ADD CONSTRAINT fk_vehicles_default_account
    FOREIGN KEY (default_account_id) REFERENCES accounts(id) ON DELETE SET NULL;
ALTER TABLE vehicles ADD CONSTRAINT fk_vehicles_default_card
    FOREIGN KEY (default_card_id) REFERENCES credit_cards(id) ON DELETE SET NULL;
