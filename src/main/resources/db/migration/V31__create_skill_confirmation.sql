CREATE TABLE skill_confirmation (
    confirmation_id TEXT PRIMARY KEY,
    session_id TEXT NOT NULL,
    user_id INTEGER NOT NULL,
    skill_code TEXT NOT NULL,
    action_code TEXT NOT NULL,
    preview_hash TEXT NOT NULL,
    data_version INTEGER NOT NULL DEFAULT 1,
    topic_version INTEGER NOT NULL DEFAULT 1,
    token_hash TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','CONSUMED','EXPIRED','INVALIDATED')),
    expires_at TEXT NOT NULL,
    consumed_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_skill_confirmation_session_status
    ON skill_confirmation (session_id, status);
CREATE INDEX idx_skill_confirmation_user_status
    ON skill_confirmation (user_id, status);
