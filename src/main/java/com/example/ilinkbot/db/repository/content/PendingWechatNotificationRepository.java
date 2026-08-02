package com.example.ilinkbot.db.repository.content;

import com.example.ilinkbot.db.model.content.PendingWechatNotificationRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Persists the latest undelivered weekly notification for each task. */
@Repository
@RequiredArgsConstructor
public class PendingWechatNotificationRepository {

    private final NamedParameterJdbcTemplate jdbc;

    /** Returns whether this task is already waiting for a fresh context token. */
    public boolean existsForTask(long weeklyTaskId) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM pending_wechat_notification WHERE weekly_task_id=:taskId",
                Map.of("taskId", weeklyTaskId), Integer.class);
        return count != null && count > 0;
    }

    /** Keeps only the newest notification because old progress messages are stale. */
    public void upsert(long userId, long weeklyTaskId, String content) {
        jdbc.update("""
                INSERT INTO pending_wechat_notification(user_id, weekly_task_id, content)
                VALUES (:userId, :taskId, :content)
                ON CONFLICT(weekly_task_id) DO UPDATE SET
                    content=excluded.content,
                    updated_at=CURRENT_TIMESTAMP
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("taskId", weeklyTaskId)
                .addValue("content", content));
    }

    /** Loads pending task summaries from newest to oldest for the current user. */
    public List<PendingWechatNotificationRecord> findByUserId(long userId, int limit) {
        return jdbc.query("""
                SELECT id, user_id, weekly_task_id, content
                FROM pending_wechat_notification
                WHERE user_id=:userId
                ORDER BY updated_at DESC, id DESC
                LIMIT :limit
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("limit", limit), this::mapRow);
    }

    /** Removes a notification only after iLink confirms that it was sent. */
    public void delete(long id) {
        jdbc.update("DELETE FROM pending_wechat_notification WHERE id=:id", Map.of("id", id));
    }

    private PendingWechatNotificationRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new PendingWechatNotificationRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getLong("weekly_task_id"),
                rs.getString("content"));
    }
}
