package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.model.GenerationContextRecord;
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
public class GenerationContextRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public Optional<GenerationContextRecord> findByUserId(long userId) {
        List<GenerationContextRecord> records = jdbcTemplate.query(
                """
                        SELECT *
                        FROM generation_context
                        WHERE user_id = :userId
                        """,
                Map.of("userId", userId),
                this::mapRow
        );
        return records.stream().findFirst();
    }

    public GenerationContextRecord upsertLatest(
            long userId,
            String latestPrompt,
            String latestSize,
            String latestImageUrl,
            Long latestTaskId
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("latestPrompt", latestPrompt)
                .addValue("latestSize", latestSize)
                .addValue("latestImageUrl", latestImageUrl)
                .addValue("latestTaskId", latestTaskId);

        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO generation_context (
                            user_id,
                            latest_prompt,
                            latest_size,
                            latest_image_url,
                            latest_task_id,
                            updated_at
                        )
                        VALUES (
                            :userId,
                            :latestPrompt,
                            :latestSize,
                            :latestImageUrl,
                            :latestTaskId,
                            CURRENT_TIMESTAMP
                        )
                        ON CONFLICT (user_id) DO UPDATE
                        SET latest_prompt = EXCLUDED.latest_prompt,
                            latest_size = EXCLUDED.latest_size,
                            latest_image_url = EXCLUDED.latest_image_url,
                            latest_task_id = EXCLUDED.latest_task_id,
                            updated_at = CURRENT_TIMESTAMP
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    private GenerationContextRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new GenerationContextRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("latest_prompt"),
                rs.getString("latest_size"),
                rs.getString("latest_image_url"),
                nullableLong(rs, "latest_task_id"),
                DbTime.getOffsetDateTime(rs, "created_at"),
                DbTime.getOffsetDateTime(rs, "updated_at")
        );
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
