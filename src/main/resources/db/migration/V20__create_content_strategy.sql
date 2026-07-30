-- ============================================================
-- V20: 内容策略与变更日志
-- 表: content_strategy, strategy_change_log
-- ============================================================

-- --------------------------------------------------
-- 1. content_strategy: 每周内容策略记录
-- --------------------------------------------------
CREATE TABLE content_strategy (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    strategy_week_start TEXT NOT NULL,
    strategy_json TEXT NOT NULL DEFAULT '{}',
    status TEXT NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'ARCHIVED', 'DRAFT')),
    unique_key TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_content_strategy_user
        FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT uk_content_strategy_keys
        UNIQUE (user_id, unique_key)
);

CREATE INDEX idx_content_strategy_user_week
    ON content_strategy (user_id, strategy_week_start DESC);

-- --------------------------------------------------
-- 2. strategy_change_log: 策略变更记录
-- --------------------------------------------------
CREATE TABLE strategy_change_log (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    strategy_id INTEGER NOT NULL,
    change_field TEXT NOT NULL,
    before_value TEXT,
    after_value TEXT,
    reason TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'APPLIED'
        CHECK (status IN ('APPLIED', 'ROLLED_BACK', 'PENDING')),
    created_time TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_strategy_log_strategy
        FOREIGN KEY (strategy_id) REFERENCES content_strategy(id) ON DELETE CASCADE
);

CREATE INDEX idx_strategy_log_strategy_time
    ON strategy_change_log (strategy_id, created_time DESC);
