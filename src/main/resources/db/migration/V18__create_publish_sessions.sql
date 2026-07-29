CREATE TABLE publish_session (
    id TEXT PRIMARY KEY,
    user_id INTEGER NOT NULL,
    draft_id TEXT NOT NULL,
    draft_version INTEGER NOT NULL DEFAULT 1,
    title TEXT NOT NULL,
    content TEXT NOT NULL,
    topics_json TEXT NOT NULL DEFAULT '[]',
    media_urls_json TEXT NOT NULL DEFAULT '[]',
    token_hash TEXT NOT NULL UNIQUE,
    status TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    started_at TEXT,
    confirmed_at TEXT,
    post_url TEXT,
    failure_code TEXT,
    failure_message TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_publish_session_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT ck_publish_session_status CHECK (status IN ('CREATED', 'FILLING', 'WAITING_USER_PUBLISH', 'CONFIRMED', 'FAILED', 'EXPIRED')),
    CONSTRAINT ck_publish_session_title CHECK (length(trim(title)) > 0),
    CONSTRAINT ck_publish_session_content CHECK (length(trim(content)) > 0)
);

CREATE INDEX idx_publish_session_user_created ON publish_session (user_id, created_at DESC);
CREATE INDEX idx_publish_session_expiry ON publish_session (status, expires_at);
