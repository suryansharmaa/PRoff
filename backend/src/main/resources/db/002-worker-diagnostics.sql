-- Additive worker diagnostics columns for existing review_entry tables.
ALTER TABLE review_entry ADD COLUMN IF NOT EXISTS started_at timestamp with time zone;
ALTER TABLE review_entry ADD COLUMN IF NOT EXISTS error_code varchar(64);
CREATE INDEX IF NOT EXISTS review_pending_started ON review_entry (state, started_at);
