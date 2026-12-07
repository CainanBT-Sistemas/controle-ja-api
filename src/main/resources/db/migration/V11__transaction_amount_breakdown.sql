ALTER TABLE transactions
    ADD COLUMN original_amount numeric(38, 2),
    ADD COLUMN interest_amount numeric(38, 2),
    ADD COLUMN fine_amount numeric(38, 2),
    ADD COLUMN surcharge_amount numeric(38, 2),
    ADD COLUMN discount_amount numeric(38, 2),
    ADD COLUMN items jsonb,
    ADD COLUMN items_base_amount numeric(38, 2),
    ADD COLUMN previous_settlement jsonb;

ALTER TABLE installment_plan
    ADD COLUMN original_amount numeric(38, 2),
    ADD COLUMN interest_amount numeric(38, 2),
    ADD COLUMN fine_amount numeric(38, 2),
    ADD COLUMN surcharge_amount numeric(38, 2),
    ADD COLUMN discount_amount numeric(38, 2);
