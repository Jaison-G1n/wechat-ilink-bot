-- V25: 重建 content_performance_review 表
-- 旧: id, post_id, user_id, review_type, summary, created_at
-- 新: id, post_id, user_id, review_period_start, review_period_end,
--     total_posts, avg_views, avg_likes, avg_collects, avg_comments,
--     top_topics_json, improvement_suggestions, review_summary,
--     unique_key, created_at

CREATE TABLE content_performance_review_new (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    post_id INTEGER,
    user_id INTEGER NOT NULL,
    review_period_start TEXT NOT NULL,
    review_period_end TEXT NOT NULL,
    total_posts INTEGER NOT NULL DEFAULT 0,
    avg_views INTEGER NOT NULL DEFAULT 0,
    avg_likes INTEGER NOT NULL DEFAULT 0,
    avg_collects INTEGER NOT NULL DEFAULT 0,
    avg_comments INTEGER NOT NULL DEFAULT 0,
    top_topics_json TEXT NOT NULL DEFAULT '[]',
    improvement_suggestions TEXT DEFAULT '',
    review_summary TEXT DEFAULT '',
    unique_key TEXT NOT NULL,
    created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE UNIQUE INDEX idx_cpr_unique ON content_performance_review_new (user_id, unique_key);
CREATE INDEX idx_cpr_user_period ON content_performance_review_new (user_id, review_period_start DESC);

INSERT INTO content_performance_review_new
    (id, post_id, user_id, review_period_start, review_period_end,
     total_posts, avg_views, avg_likes, avg_collects, avg_comments,
     top_topics_json, improvement_suggestions, review_summary,
     unique_key, created_at)
SELECT
    id, post_id, user_id,
    COALESCE(review_type, '') AS review_period_start,
    COALESCE(review_type, '') AS review_period_end,
    0 AS total_posts,
    0 AS avg_views, 0 AS avg_likes, 0 AS avg_collects, 0 AS avg_comments,
    '[]' AS top_topics_json,
    COALESCE(summary, '') AS improvement_suggestions,
    COALESCE(summary, '') AS review_summary,
    'legacy_' || id AS unique_key,
    created_at
FROM content_performance_review;

DROP TABLE content_performance_review;
ALTER TABLE content_performance_review_new RENAME TO content_performance_review;
