CREATE TABLE ephemeral_context (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_key TEXT NOT NULL,
    context_type TEXT NOT NULL,
    context_key TEXT NOT NULL DEFAULT '',
    payload_json TEXT NOT NULL DEFAULT '{}',
    summary TEXT NOT NULL DEFAULT '',
    options_json TEXT NOT NULL DEFAULT '[]',
    status TEXT NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','CONSUMED','CANCELLED','EXPIRED')),
    selected_index INTEGER NOT NULL DEFAULT -1,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TEXT NOT NULL,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_ephemeral_context_user_type UNIQUE (user_key, context_type)
);

CREATE INDEX idx_ephemeral_context_user_status_expiry
    ON ephemeral_context (user_key, status, expires_at);
