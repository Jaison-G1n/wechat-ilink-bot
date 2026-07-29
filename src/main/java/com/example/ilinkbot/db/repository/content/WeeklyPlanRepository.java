package com.example.ilinkbot.db.repository.content;

import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class WeeklyPlanRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public WeeklyPlanRecord insert(long userId, String planWeekStart, String dietPlanJson,
            String workoutPlanJson, String topicListJson, String shoppingListJson,
            String contentStrategy, Long executionReviewId, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO weekly_plan(user_id, plan_week_start, diet_plan_json, workout_plan_json,
                    topic_list_json, shopping_list_json, content_strategy, execution_review_id, unique_key)
                VALUES (:userId, :planWeekStart, :dietPlanJson, :workoutPlanJson,
                    :topicListJson, :shoppingListJson, :contentStrategy, :executionReviewId, :uniqueKey)
                RETURNING *
                """, params(userId, planWeekStart, dietPlanJson, workoutPlanJson,
                topicListJson, shoppingListJson, contentStrategy, executionReviewId, uniqueKey), this::mapRow);
    }

    public Optional<WeeklyPlanRecord> findByUniqueKey(long userId, String uniqueKey) {
        return jdbc.query("""
                SELECT * FROM weekly_plan WHERE user_id=:userId AND unique_key=:uniqueKey
                """, Map.of("userId", userId, "uniqueKey", uniqueKey), this::mapRow).stream().findFirst();
    }

    // 修复点：新增 userId+id 联合查询
    public Optional<WeeklyPlanRecord> findByIdAndUserId(long id, long userId) {
        return jdbc.query("SELECT * FROM weekly_plan WHERE id=:id AND user_id=:userId",
                Map.of("id", id, "userId", userId), this::mapRow).stream().findFirst();
    }

    public Optional<WeeklyPlanRecord> findCurrentByUser(long userId, String weekStart) {
        return jdbc.query("""
                SELECT * FROM weekly_plan WHERE user_id=:userId AND plan_week_start=:weekStart
                ORDER BY generated_at DESC LIMIT 1
                """, Map.of("userId", userId, "weekStart", weekStart), this::mapRow).stream().findFirst();
    }

    private MapSqlParameterSource params(long userId, String planWeekStart, String dietPlanJson,
            String workoutPlanJson, String topicListJson, String shoppingListJson,
            String contentStrategy, Long executionReviewId, String uniqueKey) {
        return new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("planWeekStart", planWeekStart)
                .addValue("dietPlanJson", dietPlanJson)
                .addValue("workoutPlanJson", workoutPlanJson)
                .addValue("topicListJson", topicListJson)
                .addValue("shoppingListJson", shoppingListJson)
                .addValue("contentStrategy", contentStrategy)
                .addValue("executionReviewId", executionReviewId)
                .addValue("uniqueKey", uniqueKey);
    }

    private WeeklyPlanRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new WeeklyPlanRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("plan_week_start"),
                rs.getString("diet_plan_json"),
                rs.getString("workout_plan_json"),
                rs.getString("topic_list_json"),
                rs.getString("shopping_list_json"),
                rs.getString("content_strategy"),
                getLongOrNull(rs, "execution_review_id"),
                rs.getString("unique_key"),
                parseTimestamp(rs, "generated_at"),
                parseTimestamp(rs, "created_at"),
                parseTimestamp(rs, "updated_at"));
    }

    private Long getLongOrNull(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : val;
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
