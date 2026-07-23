package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.enums.ChatMessageType;
import com.example.ilinkbot.db.enums.MessageDirection;
import com.example.ilinkbot.db.enums.MessageStatus;
import com.example.ilinkbot.db.model.ChatMessageRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ChatMessageRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ChatMessageRecord insert(
            long userId,
            String externalMessageId,
            MessageDirection direction,
            ChatMessageType messageType,
            String content,
            MessageStatus status,
            String errorMessage
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("externalMessageId", externalMessageId)
                .addValue("direction", direction.name())
                .addValue("messageType", messageType.name())
                .addValue("content", content)
                .addValue("status", status.name())
                .addValue("errorMessage", errorMessage);

        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO chat_message (
                            user_id,
                            external_message_id,
                            direction,
                            message_type,
                            content,
                            status,
                            error_message
                        )
                        VALUES (
                            :userId,
                            :externalMessageId,
                            :direction,
                            :messageType,
                            :content,
                            :status,
                            :errorMessage
                        )
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public Optional<ChatMessageRecord> insertInboundIfAbsent(long userId, String platformMessageId, String turnId, ChatMessageType type, String content) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId).addValue("platformMessageId", platformMessageId)
                .addValue("turnId", turnId).addValue("type", type.name()).addValue("content", content);
        List<ChatMessageRecord> rows = jdbcTemplate.query(
                """
                INSERT INTO chat_message (user_id, external_message_id, turn_id, direction, message_type, content, status, updated_at)
                VALUES (:userId, :platformMessageId, :turnId, 'INBOUND', :type, :content, 'RECEIVED', CURRENT_TIMESTAMP)
                ON CONFLICT DO NOTHING
                RETURNING *
                """, params, this::mapRow);
        return rows.stream().findFirst();
    }

    public Optional<ChatMessageRecord> findById(long id) {
        List<ChatMessageRecord> messages = jdbcTemplate.query(
                """
                        SELECT *
                        FROM chat_message
                        WHERE id = :id
                        """,
                Map.of("id", id),
                this::mapRow
        );
        return messages.stream().findFirst();
    }

    public Optional<ChatMessageRecord> findLatestOutboundText(long userId) {
        List<ChatMessageRecord> messages = jdbcTemplate.query(
                """
                        SELECT *
                        FROM chat_message
                        WHERE user_id = :userId
                          AND direction = 'OUTBOUND'
                          AND message_type = 'TEXT'
                          AND status = 'SENT'
                          AND content IS NOT NULL
                          AND TRIM(content) <> ''
                        ORDER BY created_at DESC, id DESC
                        LIMIT 1
                        """,
                Map.of("userId", userId),
                this::mapRow
        );
        return messages.stream().findFirst();
    }

    public List<ChatMessageRecord> findRecentTextConversation(
            long userId,
            String excludedExternalMessageId,
            int limit
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("excludedExternalMessageId", excludedExternalMessageId)
                .addValue("limit", limit);
        return jdbcTemplate.query(
                """
                        SELECT *
                        FROM (
                            SELECT *
                            FROM chat_message
                            WHERE user_id = :userId
                              AND message_type = 'TEXT'
                              AND content IS NOT NULL
                              AND TRIM(content) <> ''
                              AND (
                                  (direction = 'INBOUND' AND status = 'RECEIVED')
                                  OR (direction = 'OUTBOUND' AND status = 'SENT')
                              )
                              AND (
                                  :excludedExternalMessageId IS NULL
                                  OR external_message_id IS NULL
                                  OR external_message_id <> :excludedExternalMessageId
                              )
                            ORDER BY created_at DESC, id DESC
                            LIMIT :limit
                        ) recent
                        ORDER BY created_at ASC, id ASC
                        """,
                params,
                this::mapRow
        );
    }

    private ChatMessageRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ChatMessageRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("external_message_id"),
                MessageDirection.valueOf(rs.getString("direction")),
                ChatMessageType.valueOf(rs.getString("message_type")),
                rs.getString("content"),
                MessageStatus.valueOf(rs.getString("status")),
                rs.getString("error_message"),
                DbTime.getOffsetDateTime(rs, "created_at")
        );
    }
}
