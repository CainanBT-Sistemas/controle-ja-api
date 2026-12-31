CREATE TABLE trips (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name VARCHAR(120) NOT NULL,
    participants JSONB NOT NULL,
    expense_ids JSONB NOT NULL,
    created_at BIGINT NOT NULL
);
CREATE INDEX idx_trips_user ON trips(user_id, created_at DESC);
