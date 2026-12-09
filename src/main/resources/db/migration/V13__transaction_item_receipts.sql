ALTER TABLE transactions ADD COLUMN track_item_receipts boolean NOT NULL DEFAULT false;
ALTER TABLE transactions ADD COLUMN item_receipts_closed boolean NOT NULL DEFAULT false;
ALTER TABLE transactions ADD COLUMN item_receipt_owner_id uuid;
ALTER TABLE transactions ADD COLUMN item_receipts_applied_amount numeric(38,2) NOT NULL DEFAULT 0;
CREATE INDEX idx_transaction_receipt_owner ON transactions(item_receipt_owner_id);
CREATE TABLE transaction_item_receipts (
 id uuid PRIMARY KEY,
 owner_id uuid NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,
 user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 request_id uuid NOT NULL,
 item_id uuid,
 account_id uuid REFERENCES accounts(id) ON DELETE SET NULL,
 movement_id uuid UNIQUE REFERENCES transactions(id) ON DELETE SET NULL,
 request_account_id uuid,
 account_name varchar(255),
 amount numeric(38,2) NOT NULL CHECK(amount >= 0),
 date bigint,
 kind varchar(16) NOT NULL,
 allocations jsonb NOT NULL DEFAULT '[]',
 created_at bigint NOT NULL,
 reversed_at bigint,
 UNIQUE(user_id,request_id)
);
CREATE INDEX idx_item_receipt_owner ON transaction_item_receipts(owner_id,created_at);
