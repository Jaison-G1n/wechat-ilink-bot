CREATE TABLE pending_wechat_notification (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL,
    weekly_task_id INTEGER NOT NULL,
    content TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_pending_notification_user
        FOREIGN KEY (user_id) REFERENCES bot_user(id) ON DELETE CASCADE,
    CONSTRAINT fk_pending_notification_weekly_task
        FOREIGN KEY (weekly_task_id) REFERENCES weekly_publish_task(id) ON DELETE CASCADE,
    CONSTRAINT uk_pending_notification_weekly_task UNIQUE (weekly_task_id)
);

CREATE INDEX idx_pending_notification_user_updated
    ON pending_wechat_notification (user_id, updated_at DESC);
