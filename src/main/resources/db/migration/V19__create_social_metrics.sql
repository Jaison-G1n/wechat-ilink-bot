-- this is a test comment
-- 社交帖子表
CREATE TABLE IF NOT EXISTS social_post (
    id INTEGER PRIMARY KEY AUTOINCREMENT,

    user_id INTEGER NOT NULL,

    draft_id INTEGER,

    post_url TEXT NOT NULL,

    published_at TIMESTAMP NOT NULL,

    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,

    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);


-- 指标快照表
CREATE TABLE IF NOT EXISTS post_metrics_snapshot (

    id INTEGER PRIMARY KEY AUTOINCREMENT,

    post_id INTEGER NOT NULL,

    user_id INTEGER NOT NULL,


    view_count INTEGER NOT NULL DEFAULT 0,

    like_count INTEGER NOT NULL DEFAULT 0,

    collect_count INTEGER NOT NULL DEFAULT 0,

    comment_count INTEGER NOT NULL DEFAULT 0,

    share_count INTEGER NOT NULL DEFAULT 0,

    follower_growth INTEGER NOT NULL DEFAULT 0,


    metric_time TIMESTAMP DEFAULT CURRENT_TIMESTAMP,


    -- 幂等键
    idempotency_key TEXT NOT NULL UNIQUE,


    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,


    FOREIGN KEY(post_id)
        REFERENCES social_post(id)
);



-- 评论反馈表
CREATE TABLE IF NOT EXISTS comment_feedback (

    id INTEGER PRIMARY KEY AUTOINCREMENT,


    post_id INTEGER NOT NULL,

    user_id INTEGER NOT NULL,


    anonymous_id TEXT NOT NULL,


    content_hash TEXT NOT NULL,


    content TEXT NOT NULL,


    category TEXT,


    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,


    UNIQUE(
        post_id,
        content_hash
    ),


    FOREIGN KEY(post_id)
        REFERENCES social_post(id)
);



-- 内容复盘表
CREATE TABLE IF NOT EXISTS content_performance_review (

    id INTEGER PRIMARY KEY AUTOINCREMENT,


    post_id INTEGER NOT NULL,

    user_id INTEGER NOT NULL,


    review_type TEXT NOT NULL,


    summary TEXT,


    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,


    FOREIGN KEY(post_id)
        REFERENCES social_post(id)

);