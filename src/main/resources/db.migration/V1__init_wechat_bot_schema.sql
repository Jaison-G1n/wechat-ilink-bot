CREATE TABLE bot_user (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ilink_user_id TEXT NOT NULL,
    nickname TEXT,
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    first_seen_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_bot_user_ilink_user_id UNIQUE (ilink_user_id),
    CONSTRAINT ck_bot_user_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE INDEX idx_bot_user_last_seen_at ON bot_user (last_seen_at DESC);

CREATE TABLE chat_message (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    external_message_id TEXT,
    direction TEXT NOT NULL,
    message_type TEXT NOT NULL,
    content TEXT,
    status TEXT NOT NULL,
    error_message TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_chat_message_user FOREIGN KEY (user_id) REFERENCES bot_user (id),
    CONSTRAINT ck_chat_message_direction CHECK (direction IN ('INBOUND', 'OUTBOUND')),
    CONSTRAINT ck_chat_message_type CHECK (message_type IN ('TEXT', 'IMAGE', 'IMAGE_GENERATION', 'VISION_ANALYSIS', 'SYSTEM')),
    CONSTRAINT ck_chat_message_status CHECK (status IN ('RECEIVED', 'SENT', 'FAILED'))
);

CREATE INDEX idx_chat_message_user_created_at ON chat_message (user_id, created_at DESC);
CREATE INDEX idx_chat_message_external_message_id ON chat_message (external_message_id);

CREATE TABLE media_metadata (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    message_id INTEGER NOT NULL,
    media_type TEXT NOT NULL,
    mime_type TEXT,
    format TEXT,
    width INTEGER,
    height INTEGER,
    size_bytes INTEGER,
    source_url TEXT,
    local_reference TEXT,
    checksum_sha256 TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_media_metadata_message FOREIGN KEY (message_id) REFERENCES chat_message (id) ON DELETE CASCADE,
    CONSTRAINT ck_media_metadata_type CHECK (media_type IN ('IMAGE', 'AUDIO', 'VIDEO', 'FILE')),
    CONSTRAINT ck_media_metadata_width CHECK (width IS NULL OR width > 0),
    CONSTRAINT ck_media_metadata_height CHECK (height IS NULL OR height > 0),
    CONSTRAINT ck_media_metadata_size CHECK (size_bytes IS NULL OR size_bytes >= 0)
);

CREATE INDEX idx_media_metadata_message_id ON media_metadata (message_id);
CREATE INDEX idx_media_metadata_media_type ON media_metadata (media_type);

CREATE TABLE model_call_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER,
    message_id INTEGER,
    provider TEXT NOT NULL,
    capability TEXT NOT NULL,
    model_name TEXT NOT NULL,
    status TEXT NOT NULL,
    request_id TEXT,
    error_code TEXT,
    error_message TEXT,
    latency_ms INTEGER,
    prompt_tokens INTEGER,
    completion_tokens INTEGER,
    started_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    metadata TEXT NOT NULL DEFAULT '{}',
    CONSTRAINT fk_model_call_log_user FOREIGN KEY (user_id) REFERENCES bot_user (id),
    CONSTRAINT fk_model_call_log_message FOREIGN KEY (message_id) REFERENCES chat_message (id),
    CONSTRAINT ck_model_call_log_provider CHECK (provider IN ('DEEPSEEK', 'QWEN', 'WANX', 'OPENAI', 'OPENCLAW')),
    CONSTRAINT ck_model_call_log_capability CHECK (capability IN ('CHAT', 'VISION', 'IMAGE_GENERATION')),
    CONSTRAINT ck_model_call_log_status CHECK (status IN ('STARTED', 'SUCCEEDED', 'FAILED')),
    CONSTRAINT ck_model_call_log_latency CHECK (latency_ms IS NULL OR latency_ms >= 0)
);

CREATE INDEX idx_model_call_log_user_started_at ON model_call_log (user_id, started_at DESC);
CREATE INDEX idx_model_call_log_status_started_at ON model_call_log (status, started_at DESC);
CREATE INDEX idx_model_call_log_provider_capability ON model_call_log (provider, capability);

CREATE TABLE image_generation_task (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    source_message_id INTEGER,
    provider TEXT NOT NULL,
    model_name TEXT NOT NULL,
    provider_task_id TEXT,
    status TEXT NOT NULL,
    prompt TEXT NOT NULL,
    negative_prompt TEXT,
    image_url TEXT,
    requested_size TEXT,
    error_code TEXT,
    error_message TEXT,
    submitted_at TEXT,
    completed_at TEXT,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_image_generation_task_user FOREIGN KEY (user_id) REFERENCES bot_user (id),
    CONSTRAINT fk_image_generation_task_source_message FOREIGN KEY (source_message_id) REFERENCES chat_message (id),
    CONSTRAINT uk_image_generation_task_provider_task_id UNIQUE (provider_task_id),
    CONSTRAINT ck_image_generation_task_provider CHECK (provider IN ('WANX', 'OPENAI', 'OPENCLAW')),
    CONSTRAINT ck_image_generation_task_status CHECK (status IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELED', 'UNKNOWN'))
);

CREATE INDEX idx_image_generation_task_user_created_at ON image_generation_task (user_id, created_at DESC);
CREATE INDEX idx_image_generation_task_status_updated_at ON image_generation_task (status, updated_at DESC);
CREATE INDEX idx_image_generation_task_provider_task_id ON image_generation_task (provider_task_id);

CREATE TABLE generation_context (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    latest_prompt TEXT,
    latest_size TEXT,
    latest_image_url TEXT,
    latest_task_id INTEGER,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_generation_context_user_id UNIQUE (user_id),
    CONSTRAINT fk_generation_context_user FOREIGN KEY (user_id) REFERENCES bot_user (id),
    CONSTRAINT fk_generation_context_latest_task FOREIGN KEY (latest_task_id) REFERENCES image_generation_task (id)
);

CREATE INDEX idx_generation_context_updated_at ON generation_context (updated_at DESC);
