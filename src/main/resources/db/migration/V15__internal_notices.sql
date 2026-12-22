CREATE TABLE internal_notices (
    id uuid PRIMARY KEY,
    recipient_id uuid REFERENCES users(id) ON DELETE CASCADE,
    type varchar(16) NOT NULL CHECK (type IN ('PROMOTION','RELEASE','SYSTEM','MAINTENANCE','ACCOUNT','LEGAL')),
    title varchar(160) NOT NULL,
    body varchar(10000) NOT NULL,
    created_at bigint NOT NULL
);

CREATE INDEX idx_internal_notices_recipient_date
    ON internal_notices (recipient_id, created_at DESC, id DESC);

CREATE TABLE internal_notice_reads (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    notice_id uuid NOT NULL REFERENCES internal_notices(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, notice_id)
);

CREATE INDEX idx_internal_notice_reads_notice ON internal_notice_reads (notice_id);
