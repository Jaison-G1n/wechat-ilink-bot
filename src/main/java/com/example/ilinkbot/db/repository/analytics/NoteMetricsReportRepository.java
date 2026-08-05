package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.NoteMetricsReportRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** note_metrics_report 表：日报存档，按 (user_id, report_date) upsert 覆盖。 */
@Repository
@RequiredArgsConstructor
public class NoteMetricsReportRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public NoteMetricsReportRecord upsert(NoteMetricsReportRecord record) {
        String now = OffsetDateTime.now(ZoneOffset.UTC).toString();
        return jdbc.queryForObject("""
                INSERT INTO note_metrics_report
                    (user_id, report_date, period_days, note_count, total_likes,
                     total_collects, total_comments, total_shares, top_notes_json,
                     report_text, created_at, updated_at)
                VALUES
                    (:userId, :reportDate, :periodDays, :noteCount, :totalLikes,
                     :totalCollects, :totalComments, :totalShares, :topNotesJson,
                     :reportText, :createdAt, :updatedAt)
                ON CONFLICT (user_id, report_date) DO UPDATE SET
                    period_days = :periodDays,
                    note_count = :noteCount,
                    total_likes = :totalLikes,
                    total_collects = :totalCollects,
                    total_comments = :totalComments,
                    total_shares = :totalShares,
                    top_notes_json = :topNotesJson,
                    report_text = :reportText,
                    updated_at = :updatedAt
                RETURNING *
                """, new MapSqlParameterSource()
                        .addValue("userId", record.userId())
                        .addValue("reportDate", record.reportDate())
                        .addValue("periodDays", record.periodDays())
                        .addValue("noteCount", record.noteCount())
                        .addValue("totalLikes", record.totalLikes())
                        .addValue("totalCollects", record.totalCollects())
                        .addValue("totalComments", record.totalComments())
                        .addValue("totalShares", record.totalShares())
                        .addValue("topNotesJson", record.topNotesJson())
                        .addValue("reportText", record.reportText())
                        .addValue("createdAt", now)
                        .addValue("updatedAt", now),
                (rs, rowNum) -> mapRow(rs));
    }

    public Optional<NoteMetricsReportRecord> findByUserAndDate(long userId, String reportDate) {
        return jdbc.query("""
                SELECT * FROM note_metrics_report
                WHERE user_id = :userId AND report_date = :reportDate
                LIMIT 1
                """, Map.of("userId", userId, "reportDate", reportDate),
                (rs, rowNum) -> mapRow(rs)).stream().findFirst();
    }

    public Optional<NoteMetricsReportRecord> findLatestByUser(long userId) {
        return jdbc.query("""
                SELECT * FROM note_metrics_report
                WHERE user_id = :userId
                ORDER BY report_date DESC LIMIT 1
                """, Map.of("userId", userId), (rs, rowNum) -> mapRow(rs)).stream().findFirst();
    }

    private NoteMetricsReportRecord mapRow(ResultSet rs) throws SQLException {
        return new NoteMetricsReportRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("report_date"),
                rs.getInt("period_days"),
                rs.getInt("note_count"),
                rs.getInt("total_likes"),
                rs.getInt("total_collects"),
                rs.getInt("total_comments"),
                rs.getInt("total_shares"),
                rs.getString("top_notes_json"),
                rs.getString("report_text"),
                OffsetDateTime.parse(rs.getString("created_at")),
                OffsetDateTime.parse(rs.getString("updated_at")));
    }
}
