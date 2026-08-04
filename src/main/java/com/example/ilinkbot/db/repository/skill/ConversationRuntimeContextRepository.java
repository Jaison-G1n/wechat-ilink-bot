package com.example.ilinkbot.db.repository.skill;

import com.example.ilinkbot.context.ConversationRuntimeContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

@Repository
@RequiredArgsConstructor
public class ConversationRuntimeContextRepository {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ConversationRuntimeContext upsert(ConversationRuntimeContext context) {
        MapSqlParameterSource params = params(context);
        return jdbcTemplate.queryForObject("""
                INSERT INTO conversation_runtime_context
                    (conversation_id, user_id, active_skill_session_id, paused_skill_session_ids,
                     pending_confirmation_id, last_completed_skill_code, last_read_only_intent,
                     unrelated_turn_count, topic_version, updated_at)
                VALUES
                    (:conversationId, :userId, :activeSkillSessionId, :pausedSkillSessionIds,
                     :pendingConfirmationId, :lastCompletedSkillCode, :lastReadOnlyIntent,
                     :unrelatedTurnCount, :topicVersion, :updatedAt)
                ON CONFLICT (conversation_id, user_id) DO UPDATE SET
                    active_skill_session_id = :activeSkillSessionId,
                    paused_skill_session_ids = :pausedSkillSessionIds,
                    pending_confirmation_id = :pendingConfirmationId,
                    last_completed_skill_code = :lastCompletedSkillCode,
                    last_read_only_intent = :lastReadOnlyIntent,
                    unrelated_turn_count = :unrelatedTurnCount,
                    topic_version = :topicVersion,
                    updated_at = :updatedAt
                RETURNING *
                """, params, (rs, rowNum) -> mapRow(rs));
    }

    public Optional<ConversationRuntimeContext> findByConversationAndUser(String conversationId, long userId) {
        List<ConversationRuntimeContext> rows = jdbcTemplate.query("""
                SELECT * FROM conversation_runtime_context
                WHERE conversation_id = :conversationId AND user_id = :userId
                """,
                new MapSqlParameterSource("conversationId", conversationId).addValue("userId", userId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    private MapSqlParameterSource params(ConversationRuntimeContext context) {
        return new MapSqlParameterSource()
                .addValue("conversationId", context.conversationId())
                .addValue("userId", context.userId())
                .addValue("activeSkillSessionId", context.activeSkillSessionId())
                .addValue("pausedSkillSessionIds", toJson(context.pausedSkillSessionIds()))
                .addValue("pendingConfirmationId", context.pendingConfirmationId())
                .addValue("lastCompletedSkillCode", context.lastCompletedSkillCode())
                .addValue("lastReadOnlyIntent", context.lastReadOnlyIntent())
                .addValue("unrelatedTurnCount", context.unrelatedTurnCount())
                .addValue("topicVersion", context.topicVersion())
                .addValue("updatedAt", context.updatedAt().toString());
    }

    private ConversationRuntimeContext mapRow(ResultSet rs) throws SQLException {
        return new ConversationRuntimeContext(
                rs.getLong("id"),
                rs.getString("conversation_id"),
                rs.getLong("user_id"),
                rs.getString("active_skill_session_id"),
                fromJson(rs.getString("paused_skill_session_ids")),
                rs.getString("pending_confirmation_id"),
                rs.getString("last_completed_skill_code"),
                rs.getString("last_read_only_intent"),
                rs.getInt("unrelated_turn_count"),
                rs.getInt("topic_version"),
                Instant.parse(rs.getString("updated_at"))
        );
    }

    private String toJson(List<String> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("conversation runtime context JSON serialization failed", exception);
        }
    }

    private List<String> fromJson(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        try {
            return objectMapper.readValue(value, STRING_LIST);
        } catch (Exception exception) {
            return List.of();
        }
    }
}
