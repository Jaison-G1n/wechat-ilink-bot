package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.enums.ReminderRecurrenceType;
import com.example.ilinkbot.db.enums.ReminderStatus;
import com.example.ilinkbot.db.model.ReminderRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class ReminderRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public void insert(String id, long userId, String title, String content, OffsetDateTime remindAt,
            ReminderRecurrenceType recurrenceType, String recurrenceTime, Integer recurrenceDayOfWeek) {
        jdbc.update("""
                INSERT INTO reminder(id, user_id, title, content, remind_at, recurrence_type,
                    recurrence_time, recurrence_day_of_week, next_run_at, status)
                VALUES (:id, :userId, :title, :content, :remindAt, :recurrenceType,
                    :recurrenceTime, :recurrenceDayOfWeek, :remindAt, 'PENDING')
                """, params(id, userId, title, content, remindAt, recurrenceType,
                recurrenceTime, recurrenceDayOfWeek));
    }

    public boolean insertIfAbsent(String id, long userId, String title, String content, OffsetDateTime remindAt,
            ReminderRecurrenceType recurrenceType, String recurrenceTime, Integer recurrenceDayOfWeek) {
        return jdbc.update("""
                INSERT INTO reminder(id, user_id, title, content, remind_at, recurrence_type,
                    recurrence_time, recurrence_day_of_week, next_run_at, status)
                VALUES (:id, :userId, :title, :content, :remindAt, :recurrenceType,
                    :recurrenceTime, :recurrenceDayOfWeek, :remindAt, 'PENDING')
                ON CONFLICT(id) DO NOTHING
                """, params(id, userId, title, content, remindAt, recurrenceType,
                recurrenceTime, recurrenceDayOfWeek)) > 0;
    }

    public Optional<ReminderRecord> findById(String id) {
        return jdbc.query("""
                SELECT r.*, u.ilink_user_id
                FROM reminder r
                JOIN bot_user u ON u.id = r.user_id
                WHERE r.id = :id
                """, Map.of("id", id), this::mapRow).stream().findFirst();
    }

    public List<ReminderRecord> findActiveByUserId(long userId) {
        return jdbc.query("""
                SELECT r.*, u.ilink_user_id
                FROM reminder r
                JOIN bot_user u ON u.id = r.user_id
                WHERE r.user_id = :userId
                  AND r.status IN ('PENDING', 'PROCESSING', 'FAILED')
                ORDER BY r.next_run_at
                """, Map.of("userId", userId), this::mapRow);
    }

    public int cancel(long userId, String id) {
        return jdbc.update("""
                UPDATE reminder
                SET status = 'CANCELLED', processing_until = NULL
                WHERE id = :id AND user_id = :userId
                  AND status IN ('PENDING', 'FAILED', 'PROCESSING')
                """, Map.of("id", id, "userId", userId));
    }

    public int releaseExpiredProcessing(OffsetDateTime now) {
        return jdbc.update("""
                UPDATE reminder
                SET status = 'FAILED', processing_until = NULL
                WHERE status = 'PROCESSING' AND processing_until <= :now
                """, Map.of("now", now.toString()));
    }

    public int releaseProcessingForShutdown() {
        return jdbc.update("""
                UPDATE reminder
                SET status = 'FAILED', processing_until = NULL
                WHERE status = 'PROCESSING'
                """, Map.of());
    }

    public List<ReminderRecord> claimDue(OffsetDateTime now, OffsetDateTime processingUntil, int batchSize) {
        if (batchSize <= 0) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("now", now.toString())
                .addValue("processingUntil", processingUntil.toString())
                .addValue("batchSize", batchSize);
        List<String> ids = jdbc.query("""
                SELECT id
                FROM reminder
                WHERE status IN ('PENDING', 'FAILED')
                  AND next_run_at <= :now
                  AND (processing_until IS NULL OR processing_until <= :now)
                ORDER BY next_run_at
                LIMIT :batchSize
                """, params, (rs, rowNum) -> rs.getString("id"));
        List<String> claimedIds = new ArrayList<>();
        for (String id : ids) {
            int updated = jdbc.update("""
                    UPDATE reminder
                    SET status = 'PROCESSING', processing_until = :processingUntil
                    WHERE id = :id
                      AND status IN ('PENDING', 'FAILED')
                      AND (processing_until IS NULL OR processing_until <= :now)
                    """, new MapSqlParameterSource()
                    .addValue("id", id)
                    .addValue("now", now.toString())
                    .addValue("processingUntil", processingUntil.toString()));
            if (updated > 0) {
                claimedIds.add(id);
            }
        }
        if (claimedIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT r.*, u.ilink_user_id
                FROM reminder r
                JOIN bot_user u ON u.id = r.user_id
                WHERE r.id IN (:ids) AND r.status = 'PROCESSING'
                ORDER BY r.next_run_at
                """, Map.of("ids", claimedIds), this::mapRow);
    }

    public boolean markSent(String id, OffsetDateTime sentAt, OffsetDateTime nextRunAt) {
        return jdbc.update("""
                UPDATE reminder
                SET status = CASE WHEN :nextRunAt IS NULL THEN 'SENT' ELSE 'PENDING' END,
                    sent_at = :sentAt,
                    next_run_at = COALESCE(:nextRunAt, next_run_at),
                    processing_until = NULL
                WHERE id = :id AND status = 'PROCESSING'
                """, new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("sentAt", sentAt.toString())
                .addValue("nextRunAt", nextRunAt == null ? null : nextRunAt.toString())) > 0;
    }

    public boolean markFailed(String id) {
        return jdbc.update("""
                UPDATE reminder
                SET status = 'FAILED', processing_until = NULL
                WHERE id = :id AND status = 'PROCESSING'
                """, Map.of("id", id)) > 0;
    }

    private MapSqlParameterSource params(String id, long userId, String title, String content,
            OffsetDateTime remindAt, ReminderRecurrenceType recurrenceType, String recurrenceTime,
            Integer recurrenceDayOfWeek) {
        return new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("userId", userId)
                .addValue("title", title)
                .addValue("content", content)
                .addValue("remindAt", remindAt == null ? null : remindAt.toString())
                .addValue("recurrenceType", recurrenceType == null ? ReminderRecurrenceType.NONE.name()
                        : recurrenceType.name())
                .addValue("recurrenceTime", recurrenceTime)
                .addValue("recurrenceDayOfWeek", recurrenceDayOfWeek);
    }

    private ReminderRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ReminderRecord(
                rs.getString("id"),
                rs.getLong("user_id"),
                rs.getString("ilink_user_id"),
                rs.getString("title"),
                rs.getString("content"),
                OffsetDateTime.parse(rs.getString("remind_at")),
                ReminderRecurrenceType.valueOf(rs.getString("recurrence_type")),
                rs.getString("recurrence_time"),
                nullableInteger(rs.getObject("recurrence_day_of_week")),
                DbTime.getOffsetDateTime(rs, "next_run_at"),
                ReminderStatus.valueOf(rs.getString("status")),
                DbTime.getOffsetDateTime(rs, "created_at"),
                DbTime.getOffsetDateTime(rs, "sent_at"),
                DbTime.getOffsetDateTime(rs, "processing_until")
        );
    }

    private Integer nullableInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }
}
