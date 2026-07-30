package com.example.ilinkbot.db.repository.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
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
import org.springframework.util.StringUtils;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class DailyContentPlanRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public DailyContentPlanRecord insert(long weeklyPlanId, String planDate, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO daily_content_plan(weekly_plan_id, plan_date, unique_key)
                VALUES (:weeklyPlanId, :planDate, :uniqueKey)
                RETURNING *
                """, Map.of("weeklyPlanId", weeklyPlanId, "planDate", planDate, "uniqueKey", uniqueKey), this::mapRow);
    }

    public Optional<DailyContentPlanRecord> findByUniqueKey(long weeklyPlanId, String uniqueKey) {
        return jdbc.query("""
                SELECT * FROM daily_content_plan WHERE weekly_plan_id=:weeklyPlanId AND unique_key=:uniqueKey
                """, Map.of("weeklyPlanId", weeklyPlanId, "uniqueKey", uniqueKey), this::mapRow).stream().findFirst();
    }

    public Optional<DailyContentPlanRecord> findByUniqueKeyAndUserId(long weeklyPlanId, String uniqueKey, long userId) {
        return jdbc.query("""
                SELECT d.* FROM daily_content_plan d
                JOIN weekly_plan w ON d.weekly_plan_id = w.id
                WHERE d.weekly_plan_id=:weeklyPlanId AND d.unique_key=:uniqueKey AND w.user_id=:userId
                """, Map.of("weeklyPlanId", weeklyPlanId, "uniqueKey", uniqueKey, "userId", userId), this::mapRow).stream().findFirst();
    }

    public List<DailyContentPlanRecord> findByWeeklyPlanId(long weeklyPlanId) {
        return jdbc.query("""
                SELECT * FROM daily_content_plan WHERE weekly_plan_id=:weeklyPlanId ORDER BY plan_date
                """, Map.of("weeklyPlanId", weeklyPlanId), this::mapRow);
    }

    public Optional<DailyContentPlanRecord> findById(long id) {
        return jdbc.query("SELECT * FROM daily_content_plan WHERE id=:id",
                Map.of("id", id), this::mapRow).stream().findFirst();
    }

    // 修复点：新增通过 weekly_plan JOIN 校验 userId 归属的查询
    public Optional<DailyContentPlanRecord> findByIdAndUserId(long id, long userId) {
        return jdbc.query("""
                SELECT d.* FROM daily_content_plan d
                JOIN weekly_plan w ON d.weekly_plan_id = w.id
                WHERE d.id=:id AND w.user_id=:userId
                """, Map.of("id", id, "userId", userId), this::mapRow).stream().findFirst();
    }

    public int updateContent(long id, String contentTitle, String contentBody, String topicTagsJson,
            String coverCopy, String imagePromptJson, String imageUrlsJson, String dishStepsJson,
            String nutritionDataJson, String workoutContent, String videoScript, String voiceScript,
            String storyboardJson, String riskWarnings, String suggestedPublishTime, String status,
            String ingredientsJson) {
        return jdbc.update("""
                UPDATE daily_content_plan SET content_title=:contentTitle, content_body=:contentBody,
                    topic_tags_json=:topicTagsJson, cover_copy=:coverCopy,
                    image_prompt_json=:imagePromptJson, image_urls_json=:imageUrlsJson,
                    dish_steps_json=:dishStepsJson, nutrition_data_json=:nutritionDataJson,
                    workout_content=:workoutContent, video_script=:videoScript, voice_script=:voiceScript,
                    storyboard_json=:storyboardJson, risk_warnings=:riskWarnings,
                    suggested_publish_time=:suggestedPublishTime, status=:status,
                    ingredients_json=:ingredientsJson,
                    updated_at=CURRENT_TIMESTAMP
                WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("contentTitle", contentTitle)
                .addValue("contentBody", contentBody)
                .addValue("topicTagsJson", topicTagsJson)
                .addValue("coverCopy", coverCopy)
                .addValue("imagePromptJson", imagePromptJson)
                .addValue("imageUrlsJson", imageUrlsJson)
                .addValue("dishStepsJson", dishStepsJson)
                .addValue("nutritionDataJson", nutritionDataJson)
                .addValue("workoutContent", workoutContent)
                .addValue("videoScript", videoScript)
                .addValue("voiceScript", voiceScript)
                .addValue("storyboardJson", storyboardJson)
                .addValue("riskWarnings", riskWarnings)
                .addValue("suggestedPublishTime", suggestedPublishTime)
                .addValue("status", status)
                .addValue("ingredientsJson", ingredientsJson));
    }

    public int updateStatus(long id, String status) {
        return jdbc.update("""
                UPDATE daily_content_plan SET status=:status, updated_at=CURRENT_TIMESTAMP WHERE id=:id
                """, Map.of("id", id, "status", status));
    }

    public int updateStatusWithPrior(long id, String status, String priorStatus) {
        return jdbc.update("""
                UPDATE daily_content_plan SET status=:status, updated_at=CURRENT_TIMESTAMP
                WHERE id=:id AND status=:priorStatus
                """, Map.of("id", id, "status", status, "priorStatus", priorStatus));
    }

    public int updateContentFields(long id, String contentTitle, String contentBody,
            String topicTagsJson, String coverCopy) {
        return jdbc.update("""
                UPDATE daily_content_plan SET content_title=:contentTitle, content_body=:contentBody,
                    topic_tags_json=:topicTagsJson, cover_copy=:coverCopy,
                    updated_at=CURRENT_TIMESTAMP
                WHERE id=:id
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("contentTitle", contentTitle)
                .addValue("contentBody", contentBody)
                .addValue("topicTagsJson", topicTagsJson)
                .addValue("coverCopy", coverCopy));
    }

    private DailyContentPlanRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new DailyContentPlanRecord(
                rs.getLong("id"),
                rs.getLong("weekly_plan_id"),
                rs.getString("plan_date"),
                rs.getString("content_title"),
                rs.getString("content_body"),
                rs.getString("topic_tags_json"),
                rs.getString("cover_copy"),
                rs.getString("image_prompt_json"),
                rs.getString("image_urls_json"),
                rs.getString("dish_steps_json"),
                rs.getString("nutrition_data_json"),
                rs.getString("workout_content"),
                rs.getString("video_script"),
                rs.getString("voice_script"),
                rs.getString("storyboard_json"),
                rs.getString("risk_warnings"),
                rs.getString("suggested_publish_time"),
                rs.getString("unique_key"),
                rs.getString("status"),
                parseTimestamp(rs, "generated_at"),
                parseTimestamp(rs, "created_at"),
                parseTimestamp(rs, "updated_at"),
                rs.getString("ingredients_json"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
