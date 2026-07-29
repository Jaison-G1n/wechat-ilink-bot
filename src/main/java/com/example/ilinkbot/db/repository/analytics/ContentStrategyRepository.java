package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.ContentStrategyRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class ContentStrategyRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public ContentStrategyRecord insert(long userId, String strategyWeekStart,
            String strategyJson, String status, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO content_strategy(user_id, strategy_week_start,
                    strategy_json, status, unique_key)
                VALUES (:userId, :strategyWeekStart,
                    :strategyJson, :status, :uniqueKey)
                RETURNING *
                """, new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("strategyWeekStart", strategyWeekStart)
                .addValue("strategyJson", strategyJson)
                .addValue("status", status)
                .addValue("uniqueKey", uniqueKey),
                this::mapRow);
    }

    public Optional<ContentStrategyRecord> findActiveStrategy(long userId) {
        return jdbc.query("""
                SELECT * FROM content_strategy
                WHERE user_id=:userId AND status='ACTIVE'
                ORDER BY strategy_week_start DESC LIMIT 1
                """, Map.of("userId", userId), this::mapRow).stream().findFirst();
    }

    public Optional<ContentStrategyRecord> findById(long id) {
        return jdbc.query("SELECT * FROM content_strategy WHERE id=:id",
                Map.of("id", id), this::mapRow).stream().findFirst();
    }

    public Optional<ContentStrategyRecord> findByUserIdAndWeek(long userId, String weekStart) {
        return jdbc.query("""
                SELECT * FROM content_strategy
                WHERE user_id=:userId AND strategy_week_start=:weekStart
                """, Map.of("userId", userId, "weekStart", weekStart),
                this::mapRow).stream().findFirst();
    }
    public Optional<ContentStrategyRecord> findByUserIdAndStatus(long userId, String status) {
        return jdbc.query("""
                SELECT * FROM content_strategy
                WHERE user_id=:userId AND status=:status
                ORDER BY strategy_week_start DESC LIMIT 1
                """, Map.of("userId", userId, "status", status),
                this::mapRow).stream().findFirst();
    }

    public int updateStatus(long id, String status) {
        return jdbc.update("""
                UPDATE content_strategy SET status=:status, updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, Map.of("id", id, "status", status));
    }

    public int updateStrategyJson(long id, String strategyJson) {
        return jdbc.update("""
                UPDATE content_strategy SET strategy_json=:strategyJson,
                    updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, Map.of("id", id, "strategyJson", strategyJson));
    }

    private ContentStrategyRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ContentStrategyRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("strategy_week_start"),
                rs.getString("strategy_json"),
                rs.getString("status"),
                rs.getString("unique_key"),
                parseTimestamp(rs, "created_at"),
                parseTimestamp(rs, "updated_at"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}