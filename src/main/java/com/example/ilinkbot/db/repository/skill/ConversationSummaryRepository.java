package com.example.ilinkbot.db.repository.skill;

import com.example.ilinkbot.context.ConversationSummary;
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
public class ConversationSummaryRepository {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    public ConversationSummary upsert(ConversationSummary summary) {
        MapSqlParameterSource params = params(summary);
        return jdbcTemplate.queryForObject("""
                INSERT INTO conversation_summary
                    (user_id, conversation_id, topic, goal, constraints, decisions, open_items,
                     active_skill_session_id, paused_skill_session_ids, created_at, updated_at, version)
                VALUES
                    (:userId, :conversationId, :topic, :goal, :constraints, :decisions, :openItems,
                     :activeSkillSessionId, :pausedSkillSessionIds, :createdAt, :updatedAt, 1)
                ON CONFLICT (user_id, conversation_id) DO UPDATE SET
                    topic = :topic,
                    goal = :goal,
                    constraints = :constraints,
                    decisions = :decisions,
                    open_items = :openItems,
                    active_skill_session_id = :activeSkillSessionId,
                    paused_skill_session_ids = :pausedSkillSessionIds,
                    updated_at = :updatedAt,
                    version = version + 1
                RETURNING *
                """, params, (rs, rowNum) -> mapRow(rs));
    }

    public Optional<ConversationSummary> findByUserAndConversation(long userId, String conversationId) {
        List<ConversationSummary> rows = jdbcTemplate.query("""
                SELECT * FROM conversation_summary
                WHERE user_id = :userId AND conversation_id = :conversationId
                """,
                new MapSqlParameterSource("userId", userId).addValue("conversationId", conversationId),
                (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    private MapSqlParameterSource params(ConversationSummary summary) {
        return new MapSqlParameterSource()
                .addValue("userId", summary.userId())
                .addValue("conversationId", summary.conversationId())
                .addValue("topic", summary.topic() == null ? "" : summary.topic())
                .addValue("goal", summary.goal() == null ? "" : summary.goal())
                .addValue("constraints", toJson(summary.constraints()))
                .addValue("decisions", toJson(summary.decisions()))
                .addValue("openItems", toJson(summary.openItems()))
                .addValue("activeSkillSessionId", summary.activeSkillSessionId())
                .addValue("pausedSkillSessionIds", toJson(summary.pausedSkillSessionIds()))
                .addValue("createdAt", summary.createdAt().toString())
                .addValue("updatedAt", summary.updatedAt().toString());
    }

    private ConversationSummary mapRow(ResultSet rs) throws SQLException {
        return new ConversationSummary(
                rs.getLong("summary_id"),
                rs.getLong("user_id"),
                rs.getString("conversation_id"),
                rs.getString("topic"),
                rs.getString("goal"),
                fromJson(rs.getString("constraints")),
                fromJson(rs.getString("decisions")),
                fromJson(rs.getString("open_items")),
                rs.getString("active_skill_session_id"),
                fromJson(rs.getString("paused_skill_session_ids")),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")),
                rs.getLong("version")
        );
    }

    private String toJson(List<String> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("conversation summary JSON serialization failed", exception);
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
