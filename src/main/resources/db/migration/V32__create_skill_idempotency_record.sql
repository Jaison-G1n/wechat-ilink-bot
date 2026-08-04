CREATE TABLE skill_idempotency_record (
    idempotency_key TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL,
    skill_code TEXT NOT NULL,
    action_code TEXT NOT NULL,
    request_fingerprint TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'IN_PROGRESS'
        CHECK (status IN ('IN_PROGRESS','COMPLETED','FAILED')),
    result_reference TEXT DEFAULT '',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    completed_at TEXT
);
