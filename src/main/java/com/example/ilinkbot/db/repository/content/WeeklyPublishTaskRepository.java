package com.example.ilinkbot.db.repository.content;

import com.example.ilinkbot.db.model.content.WeeklyPublishTaskRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

/** 读写周计划发布任务，不把确认状态只放在内存里。 */
@Repository
@RequiredArgsConstructor
public class WeeklyPublishTaskRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public WeeklyPublishTaskRecord insert(long userId, long weeklyPlanId, String publishTime,
            String timezone, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO weekly_publish_task(user_id, weekly_plan_id, publish_time, timezone, unique_key)
                VALUES (:userId, :weeklyPlanId, :publishTime, :timezone, :uniqueKey)
                RETURNING *
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("weeklyPlanId", weeklyPlanId)
                .addValue("publishTime", publishTime)
                .addValue("timezone", timezone)
                .addValue("uniqueKey", uniqueKey), this::mapRow);
    }

    public Optional<WeeklyPublishTaskRecord> findByIdAndUserId(long id, long userId) {
        return query("SELECT * FROM weekly_publish_task WHERE id=:id AND user_id=:userId",
                Map.of("id", id, "userId", userId));
    }

    public Optional<WeeklyPublishTaskRecord> findByPlanIdAndUserId(long weeklyPlanId, long userId) {
        return query("""
                SELECT * FROM weekly_publish_task
                WHERE weekly_plan_id=:weeklyPlanId AND user_id=:userId
                ORDER BY created_at DESC LIMIT 1
                """, Map.of("weeklyPlanId", weeklyPlanId, "userId", userId));
    }

    public Optional<WeeklyPublishTaskRecord> findLatestPending(long userId) {
        return query("""
                SELECT * FROM weekly_publish_task
                WHERE user_id=:userId AND status IN ('AWAITING_CONFIRMATION','PREPARING')
                ORDER BY created_at DESC LIMIT 1
                """, Map.of("userId", userId));
    }

    public Optional<WeeklyPublishTaskRecord> findLatest(long userId) {
        return query("""
                SELECT * FROM weekly_publish_task
                WHERE user_id=:userId ORDER BY created_at DESC LIMIT 1
                """, Map.of("userId", userId));
    }

    public int updateStatus(long id, String status, String lastError) {
        return jdbc.update("""
                UPDATE weekly_publish_task SET status=:status, last_error=:lastError,
                    updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("status", status)
                .addValue("lastError", lastError == null ? "" : lastError));
    }

    public int updatePublishTime(long id, String publishTime) {
        return jdbc.update("""
                UPDATE weekly_publish_task SET publish_time=:publishTime,
                    updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, Map.of("id", id, "publishTime", publishTime));
    }

    private Optional<WeeklyPublishTaskRecord> query(String sql, Map<String, ?> params) {
        return jdbc.query(sql, params, this::mapRow).stream().findFirst();
    }

    private WeeklyPublishTaskRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WeeklyPublishTaskRecord(
                rs.getLong("id"), rs.getLong("user_id"), rs.getLong("weekly_plan_id"),
                rs.getString("status"), rs.getString("publish_time"), rs.getString("timezone"),
                rs.getString("unique_key"), rs.getString("last_error"),
                parseTimestamp(rs, "created_at"), parseTimestamp(rs, "updated_at"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                .atOffset(ZoneOffset.UTC);
    }
}
