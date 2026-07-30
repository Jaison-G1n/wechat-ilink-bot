-- V21: 对齐 post_metrics_snapshot 列名
ALTER TABLE post_metrics_snapshot RENAME COLUMN idempotency_key TO unique_key;
ALTER TABLE post_metrics_snapshot RENAME COLUMN metric_time TO snapshot_time;