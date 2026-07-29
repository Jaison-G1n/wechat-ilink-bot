CREATE TABLE publish_draft (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    daily_content_plan_id INTEGER,
    title TEXT NOT NULL DEFAULT '',
    body TEXT NOT NULL DEFAULT '',
    topic_tags_json TEXT NOT NULL DEFAULT '[]',
    cover_copy TEXT NOT NULL DEFAULT '',
    status TEXT NOT NULL DEFAULT 'GENERATING'
        CHECK (status IN (
            'GENERATING','VALIDATING','WAITING_APPROVAL','APPROVED','READY_TO_FILL',
            'WAITING_USER_PUBLISH','PUBLISHED',
            'VALIDATION_FAILED','FILL_FAILED','PUBLISH_FAILED','CANCELLED','EXPIRED'
        )),
    platform_type TEXT NOT NULL DEFAULT 'XIAOHONGSHU',
    unique_key TEXT NOT NULL,
    source TEXT NOT NULL DEFAULT 'DAILY_CONTENT',
    risk_warnings TEXT DEFAULT '',
    validation_result TEXT DEFAULT '',
    published_url TEXT,
    published_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_publish_draft_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_publish_draft_daily FOREIGN KEY (daily_content_plan_id) REFERENCES daily_content_plan(id) ON DELETE SET NULL,
    CONSTRAINT uk_publish_draft_key UNIQUE (user_id, unique_key)
);

CREATE TABLE publish_media (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    draft_id INTEGER NOT NULL,
    media_url TEXT NOT NULL,
    image_prompt TEXT DEFAULT '',
    media_type TEXT NOT NULL DEFAULT 'IMAGE' CHECK (media_type IN ('IMAGE','VIDEO','AUDIO')),
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_publish_media_draft FOREIGN KEY (draft_id) REFERENCES publish_draft(id) ON DELETE CASCADE
);

CREATE INDEX idx_publish_draft_user_status ON publish_draft (user_id, status, created_at DESC);
CREATE INDEX idx_publish_draft_plan ON publish_draft (daily_content_plan_id);
CREATE INDEX idx_publish_media_draft ON publish_media (draft_id, sort_order);
