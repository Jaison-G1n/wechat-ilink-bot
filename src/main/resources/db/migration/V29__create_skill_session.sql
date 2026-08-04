CREATE TABLE skill_session (
    session_id TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL,
    conversation_id TEXT NOT NULL,
    skill_code TEXT NOT NULL,
    skill_version INTEGER NOT NULL DEFAULT 1,
    action_code TEXT NOT NULL,
    current_state TEXT NOT NULL DEFAULT 'ACTIVE'
        CHECK (current_state IN ('ACTIVE','PAUSED','COMPLETED','CANCELLED','EXPIRED')),
    collected_parameters TEXT NOT NULL DEFAULT '{}',
    missing_fields TEXT NOT NULL DEFAULT '[]',
    expected_input_schema TEXT NOT NULL DEFAULT '[]',
    last_question TEXT DEFAULT '',
    topic_summary TEXT DEFAULT '',
    preview_data TEXT NOT NULL DEFAULT '{}',
    confirmation_id TEXT,
    idempotency_key TEXT,
    data_version INTEGER NOT NULL DEFAULT 1,
    expires_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX idx_skill_session_user_conversation_state
    ON skill_session (user_id, conversation_id, current_state);
CREATE INDEX idx_skill_session_expires_at
    ON skill_session (expires_at);
