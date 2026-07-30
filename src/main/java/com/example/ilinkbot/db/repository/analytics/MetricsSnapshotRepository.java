package com.example.ilinkbot.db.repository.analytics;

import com.example.ilinkbot.db.model.analytics.MetricsSnapshotRecord;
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

@Repository
@RequiredArgsConstructor
public class MetricsSnapshotRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public MetricsSnapshotRecord insert(long userId,long postId, int viewCount, int likeCount,
            int collectCount, int commentCount, int shareCount, int followerGrowth,
            String snapshotTime, String uniqueKey) {
        return jdbc.queryForObject("""
                INSERT INTO post_metrics_snapshot(user_id, post_id, view_count, like_count,
                    collect_count, comment_count, share_count, follower_growth,
                    snapshot_time, unique_key)
                VALUES (:userId, :postId, :viewCount, :likeCount,
                    :collectCount, :commentCount, :shareCount, :followerGrowth,
                    :snapshotTime, :uniqueKey)
                RETURNING *
                """, new MapSqlParameterSource()
                        .addValue("userId", userId)
                .addValue("postId", postId)
                .addValue("viewCount", viewCount)
                .addValue("likeCount", likeCount)
                .addValue("collectCount", collectCount)
                .addValue("commentCount", commentCount)
                .addValue("shareCount", shareCount)
                .addValue("followerGrowth", followerGrowth)
                .addValue("snapshotTime", snapshotTime)
                .addValue("uniqueKey", uniqueKey),
                this::mapRow);
    }

    public Optional<MetricsSnapshotRecord> findByPostIdAndUniqueKey(long postId, String uniqueKey) {
        return jdbc.query("""
                SELECT * FROM post_metrics_snapshot
                WHERE post_id=:postId AND unique_key=:uniqueKey
                """, Map.of("postId", postId, "uniqueKey", uniqueKey), this::mapRow).stream().findFirst();
    }

    public List<MetricsSnapshotRecord> findByPostId(long postId) {
        return jdbc.query("""
                SELECT * FROM post_metrics_snapshot WHERE post_id=:postId ORDER BY snapshot_time DESC
                """, Map.of("postId", postId), this::mapRow);
    }

    public Optional<MetricsSnapshotRecord> findLatestByPostId(long postId) {
        return jdbc.query("""
                SELECT * FROM post_metrics_snapshot WHERE post_id=:postId
                ORDER BY snapshot_time DESC LIMIT 1
                """, Map.of("postId", postId), this::mapRow).stream().findFirst();
    }

    private MetricsSnapshotRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new MetricsSnapshotRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getLong("post_id"),
                rs.getInt("view_count"),
                rs.getInt("like_count"),
                rs.getInt("collect_count"),
                rs.getInt("comment_count"),
                rs.getInt("share_count"),
                rs.getInt("follower_growth"),
                parseTimestamp(rs, "snapshot_time"),
                rs.getString("unique_key"),
                parseTimestamp(rs, "created_at"));
    }

    private static OffsetDateTime parseTimestamp(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        if (!StringUtils.hasText(value)) return null;
        if (value.contains("T")) return OffsetDateTime.parse(value);
        return LocalDateTime.parse(value, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.UTC);
    }
}
