CREATE TABLE conversation_runtime_context (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    conversation_id TEXT NOT NULL,
    user_id INTEGER NOT NULL,
    active_skill_session_id TEXT,
    paused_skill_session_ids TEXT NOT NULL DEFAULT '[]',
    pending_confirmation_id TEXT,
    last_completed_skill_code TEXT,
    last_read_only_intent TEXT,
    unrelated_turn_count INTEGER NOT NULL DEFAULT 0,
    topic_version INTEGER NOT NULL DEFAULT 1,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_conversation_runtime_user UNIQUE (conversation_id, user_id)
);
