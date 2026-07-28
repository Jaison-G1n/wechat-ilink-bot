ALTER TABLE reminder ADD COLUMN recurrence_type TEXT NOT NULL DEFAULT 'NONE';
ALTER TABLE reminder ADD COLUMN recurrence_time TEXT;
ALTER TABLE reminder ADD COLUMN recurrence_day_of_week INTEGER;
ALTER TABLE reminder ADD COLUMN next_run_at TEXT;

UPDATE reminder
SET next_run_at = remind_at
WHERE next_run_at IS NULL;

CREATE INDEX idx_reminder_next_run ON reminder (status, next_run_at, processing_until);
