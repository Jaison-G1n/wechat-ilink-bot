CREATE TABLE reminder (
    id TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL,
    title TEXT NOT NULL,
    content TEXT,
    remind_at TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at TEXT,
    processing_until TEXT,
    CONSTRAINT fk_reminder_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT ck_reminder_status CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'CANCELLED', 'FAILED')),
    CONSTRAINT ck_reminder_title CHECK (length(trim(title)) > 0)
);

CREATE INDEX idx_reminder_user_status_time ON reminder (user_id, status, remind_at);
CREATE INDEX idx_reminder_due ON reminder (status, remind_at, processing_until);
