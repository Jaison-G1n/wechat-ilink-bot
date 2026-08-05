package com.example.ilinkbot.db.repository.skill;

import com.example.ilinkbot.skill.runtime.session.SkillSession;
import com.example.ilinkbot.skill.runtime.session.SkillSessionState;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class SkillSessionRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public void insert(SkillSession session) {
        MapSqlParameterSource params = baseParams(session);
        jdbcTemplate.update("""
                INSERT INTO skill_session
                    (session_id, user_id, conversation_id, skill_code, skill_version, action_code,
                     current_state, collected_parameters, missing_fields, expected_input_schema,
                     last_question, topic_summary, preview_data, step_outputs, confirmation_id, idempotency_key,
                     data_version, expires_at, created_at, updated_at, version)
                VALUES
                    (:sessionId, :userId, :conversationId, :skillCode, :skillVersion, :actionCode,
                     :currentState, :collectedParameters, :missingFields, :expectedInputSchema,
                     :lastQuestion, :topicSummary, :previewData, :stepOutputs, :confirmationId, :idempotencyKey,
                     :dataVersion, :expiresAt, :createdAt, :updatedAt, :version)
                """, params);
    }

    public Optional<SkillSession> findById(String sessionId, long userId) {
        List<SkillSession> rows = jdbcTemplate.query("""
                SELECT * FROM skill_session
                WHERE session_id = :sessionId AND user_id = :userId
                """, new MapSqlParameterSource("sessionId", sessionId).addValue("userId", userId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public Optional<SkillSession> findActiveByConversation(String conversationId, long userId) {
        List<SkillSession> rows = jdbcTemplate.query("""
                SELECT * FROM skill_session
                WHERE conversation_id = :conversationId AND user_id = :userId
                  AND current_state = 'ACTIVE'
                ORDER BY updated_at DESC LIMIT 1
                """,
                new MapSqlParameterSource("conversationId", conversationId).addValue("userId", userId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    public Optional<SkillSession> findLatestBySkill(String conversationId, long userId, String skillCode) {
        List<SkillSession> rows = jdbcTemplate.query("""
                SELECT * FROM skill_session
                WHERE conversation_id = :conversationId AND user_id = :userId AND skill_code = :skillCode
                ORDER BY updated_at DESC LIMIT 1
                """,
                new MapSqlParameterSource("conversationId", conversationId)
                        .addValue("userId", userId).addValue("skillCode", skillCode),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    /** 乐观锁更新：只允许在当前 version 上推进，防止并发覆盖。 */
    public boolean updateWithVersion(SkillSession session) {
        MapSqlParameterSource params = baseParams(session);
        params.addValue("expectedVersion", session.version());
        int updated = jdbcTemplate.update("""
                UPDATE skill_session SET
                    action_code = :actionCode,
                    current_state = :currentState,
                    collected_parameters = :collectedParameters,
                    missing_fields = :missingFields,
                    expected_input_schema = :expectedInputSchema,
                    last_question = :lastQuestion,
                    topic_summary = :topicSummary,
                    preview_data = :previewData,
                    step_outputs = :stepOutputs,
                    confirmation_id = :confirmationId,
                    idempotency_key = :idempotencyKey,
                    data_version = :dataVersion,
                    expires_at = :expiresAt,
                    updated_at = :updatedAt,
                    version = version + 1
                WHERE session_id = :sessionId AND version = :expectedVersion
                """, params);
        return updated == 1;
    }

    private MapSqlParameterSource baseParams(SkillSession session) {
        return new MapSqlParameterSource()
                .addValue("sessionId", session.sessionId())
                .addValue("userId", session.userId())
                .addValue("conversationId", session.conversationId())
                .addValue("skillCode", session.skillCode())
                .addValue("skillVersion", session.skillVersion())
                .addValue("actionCode", session.actionCode())
                .addValue("currentState", session.currentState().name())
                .addValue("collectedParameters", toJson(session.collectedParameters()))
                .addValue("missingFields", toJson(session.missingFields()))
                .addValue("expectedInputSchema", toJson(session.expectedInputSchema()))
                .addValue("lastQuestion", session.lastQuestion() == null ? "" : session.lastQuestion())
                .addValue("topicSummary", session.topicSummary() == null ? "" : session.topicSummary())
                .addValue("previewData", toJson(session.previewData()))
                .addValue("stepOutputs", toJson(session.stepOutputs()))
                .addValue("confirmationId", session.confirmationId())
                .addValue("idempotencyKey", session.idempotencyKey())
                .addValue("dataVersion", session.dataVersion())
                .addValue("expiresAt", session.expiresAt() == null ? null : session.expiresAt().toString())
                .addValue("createdAt", session.createdAt().toString())
                .addValue("updatedAt", session.updatedAt().toString())
                .addValue("version", session.version());
    }

    private SkillSession mapRow(ResultSet rs) throws SQLException {
        return new SkillSession(
                rs.getString("session_id"),
                rs.getLong("user_id"),
                rs.getString("conversation_id"),
                rs.getString("skill_code"),
                rs.getInt("skill_version"),
                rs.getString("action_code"),
                SkillSessionState.valueOf(rs.getString("current_state")),
                fromJson(rs.getString("collected_parameters"), MAP_TYPE),
                fromJsonList(rs.getString("missing_fields"), com.example.ilinkbot.routing.MissingField.class),
                fromJsonList(rs.getString("expected_input_schema"), com.example.ilinkbot.routing.ExpectedInputSchema.class),
                rs.getString("last_question"),
                rs.getString("topic_summary"),
                fromJson(rs.getString("preview_data"), MAP_TYPE),
                fromJsonMapList(rs.getString("step_outputs")),
                rs.getString("confirmation_id"),
                rs.getString("idempotency_key"),
                rs.getInt("data_version"),
                instant(rs.getString("expires_at")),
                instant(rs.getString("created_at")),
                instant(rs.getString("updated_at")),
                rs.getLong("version")
        );
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("skill session JSON serialization failed", exception);
        }
    }

    private Map<String, Object> fromJson(String value, TypeReference<Map<String, Object>> type) {
        if (!StringUtils.hasText(value)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(value, type);
        } catch (Exception exception) {
            return Map.of();
        }
    }

    private <T> List<T> fromJsonList(String value, Class<T> type) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(value, objectMapper.getTypeFactory().constructCollectionType(List.class, type));
        } catch (Exception exception) {
            return List.of();
        }
    }

    private List<Map<String, Object>> fromJsonMapList(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(value,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
        } catch (Exception exception) {
            return List.of();
        }
    }

    private Instant instant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
