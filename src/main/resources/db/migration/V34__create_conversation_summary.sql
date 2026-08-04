CREATE TABLE conversation_summary (
    summary_id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    conversation_id TEXT NOT NULL,
    topic TEXT DEFAULT '',
    goal TEXT DEFAULT '',
    constraints TEXT NOT NULL DEFAULT '[]',
    decisions TEXT NOT NULL DEFAULT '[]',
    open_items TEXT NOT NULL DEFAULT '[]',
    active_skill_session_id TEXT,
    paused_skill_session_ids TEXT NOT NULL DEFAULT '[]',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT uq_conversation_summary_user UNIQUE (user_id, conversation_id)
);

CREATE INDEX idx_conversation_summary_user_conversation
    ON conversation_summary (user_id, conversation_id);
CREATE UNIQUE INDEX uq_conversation_summary_user
    ON conversation_summary (user_id, conversation_id);
