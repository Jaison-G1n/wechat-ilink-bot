CREATE TABLE weekly_publish_task (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    weekly_plan_id INTEGER NOT NULL,
    status TEXT NOT NULL DEFAULT 'AWAITING_CONFIRMATION'
        CHECK (status IN ('AWAITING_CONFIRMATION','PREPARING','SCHEDULED','FAILED','CANCELLED')),
    publish_time TEXT NOT NULL,
    timezone TEXT NOT NULL DEFAULT 'Asia/Shanghai',
    unique_key TEXT NOT NULL,
    last_error TEXT DEFAULT '',
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_weekly_publish_task_user FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_weekly_publish_task_plan FOREIGN KEY (weekly_plan_id) REFERENCES weekly_plan(id) ON DELETE CASCADE,
    CONSTRAINT uk_weekly_publish_task_key UNIQUE (user_id, unique_key)
);

CREATE INDEX idx_weekly_publish_task_user_status
    ON weekly_publish_task (user_id, status, created_at DESC);
CREATE INDEX idx_weekly_publish_task_plan
    ON weekly_publish_task (weekly_plan_id);
