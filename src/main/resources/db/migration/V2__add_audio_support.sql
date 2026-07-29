CREATE TABLE audio_task_context (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    instruction TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'PENDING',
    expires_at TEXT NOT NULL,
    consumed_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_audio_task_context_user FOREIGN KEY (user_id) REFERENCES bot_user (id),
    CONSTRAINT ck_audio_task_context_status CHECK (status IN ('PENDING', 'CONSUMED', 'EXPIRED'))
);

CREATE INDEX idx_audio_task_context_user_status_expires_at
    ON audio_task_context (user_id, status, expires_at DESC);

CREATE INDEX idx_audio_task_context_expires_at
    ON audio_task_context (expires_at DESC);
