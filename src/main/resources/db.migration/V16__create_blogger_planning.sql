CREATE TABLE weekly_plan (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    plan_week_start TEXT NOT NULL,
    diet_plan_json TEXT NOT NULL DEFAULT '{}',
    workout_plan_json TEXT NOT NULL DEFAULT '{}',
    topic_list_json TEXT NOT NULL DEFAULT '[]',
    shopping_list_json TEXT NOT NULL DEFAULT '[]',
    content_strategy TEXT DEFAULT '',
    execution_review_id INTEGER,
    unique_key TEXT NOT NULL,
    generated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_weekly_plan_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT uk_weekly_plan_key UNIQUE (user_id, unique_key)
);

CREATE TABLE daily_content_plan (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    weekly_plan_id INTEGER NOT NULL,
    plan_date TEXT NOT NULL,
    content_title TEXT DEFAULT '',
    content_body TEXT DEFAULT '',
    topic_tags_json TEXT DEFAULT '[]',
    cover_copy TEXT DEFAULT '',
    image_prompt_json TEXT DEFAULT '[]',
    image_urls_json TEXT DEFAULT '[]',
    dish_steps_json TEXT DEFAULT '[]',
    nutrition_data_json TEXT DEFAULT '{}',
    workout_content TEXT DEFAULT '',
    video_script TEXT DEFAULT '',
    voice_script TEXT DEFAULT '',
    storyboard_json TEXT DEFAULT '[]',
    risk_warnings TEXT DEFAULT '',
    suggested_publish_time TEXT,
    unique_key TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','GENERATED','MODIFIED','CONTENT_READY')),
    generated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_daily_plan_weekly FOREIGN KEY (weekly_plan_id) REFERENCES weekly_plan(id) ON DELETE CASCADE,
    CONSTRAINT uk_daily_plan_key UNIQUE (weekly_plan_id, unique_key)
);

CREATE INDEX idx_weekly_plan_user_week ON weekly_plan (user_id, plan_week_start DESC);
CREATE INDEX idx_daily_plan_weekly_date ON daily_content_plan (weekly_plan_id, plan_date);
