CREATE TABLE user_memory (
    memory_id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    scope TEXT NOT NULL,
    memory_key TEXT NOT NULL,
    value TEXT NOT NULL,
    normalized_value TEXT DEFAULT '',
    source TEXT NOT NULL DEFAULT 'USER_EXPLICIT',
    confidence INTEGER NOT NULL DEFAULT 100,
    confirmed_by_user INTEGER NOT NULL DEFAULT 0,
    status TEXT NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE','INACTIVE','EXPIRED','DELETED')),
    expires_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version INTEGER NOT NULL DEFAULT 1
);

CREATE INDEX idx_user_memory_user_scope ON user_memory (user_id, scope);
CREATE INDEX idx_user_memory_user_status ON user_memory (user_id, status);
