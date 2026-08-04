CREATE TABLE weekly_health_content_plan (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    week_start TEXT NOT NULL,
    week_end TEXT NOT NULL,
    overall_goal TEXT DEFAULT '',
    plan_json TEXT NOT NULL DEFAULT '{}',
    status TEXT NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','CONFIRMED','CANCELLED')),
    unique_key TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    version INTEGER NOT NULL DEFAULT 1,
    CONSTRAINT fk_weekly_content_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT uk_weekly_content_key UNIQUE (user_id, unique_key)
);

CREATE TABLE weekly_health_content_day (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    weekly_plan_id INTEGER NOT NULL,
    plan_date TEXT NOT NULL,
    day_json TEXT NOT NULL DEFAULT '{}',
    status TEXT NOT NULL DEFAULT 'DRAFT',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_weekly_content_day_plan FOREIGN KEY (weekly_plan_id)
        REFERENCES weekly_health_content_plan(id) ON DELETE CASCADE
);

CREATE INDEX idx_weekly_content_user_week
    ON weekly_health_content_plan (user_id, week_start, status);
CREATE INDEX idx_weekly_content_day_plan
    ON weekly_health_content_day (weekly_plan_id, plan_date);
