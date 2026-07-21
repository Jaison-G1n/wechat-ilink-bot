package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.enums.ImageGenerationStatus;
import com.example.ilinkbot.db.enums.ModelProvider;
import com.example.ilinkbot.db.model.ImageGenerationTaskRecord;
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
public class ImageGenerationTaskRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public ImageGenerationTaskRecord createPending(
            long userId,
            Long sourceMessageId,
            ModelProvider provider,
            String modelName,
            String prompt,
            String negativePrompt,
            String requestedSize
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("userId", userId)
                .addValue("sourceMessageId", sourceMessageId)
                .addValue("provider", provider.name())
                .addValue("modelName", modelName)
                .addValue("prompt", prompt)
                .addValue("negativePrompt", negativePrompt)
                .addValue("requestedSize", requestedSize);

        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO image_generation_task (
                            user_id,
                            source_message_id,
                            provider,
                            model_name,
                            status,
                            prompt,
                            negative_prompt,
                            requested_size
                        )
                        VALUES (
                            :userId,
                            :sourceMessageId,
                            :provider,
                            :modelName,
                            'PENDING',
                            :prompt,
                            :negativePrompt,
                            :requestedSize
                        )
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public ImageGenerationTaskRecord updateProviderTask(long id, String providerTaskId, ImageGenerationStatus status) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("providerTaskId", providerTaskId)
                .addValue("status", status.name());

        return jdbcTemplate.queryForObject(
                """
                        UPDATE image_generation_task
                        SET provider_task_id = :providerTaskId,
                            status = :status,
                            submitted_at = CURRENT_TIMESTAMP,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = :id
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public ImageGenerationTaskRecord updateStatus(
            long id,
            ImageGenerationStatus status,
            String imageUrl,
            String errorCode,
            String errorMessage
    ) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("id", id)
                .addValue("status", status.name())
                .addValue("imageUrl", imageUrl)
                .addValue("errorCode", errorCode)
                .addValue("errorMessage", errorMessage)
                .addValue("completed", isTerminal(status));

        return jdbcTemplate.queryForObject(
                """
                        UPDATE image_generation_task
                        SET status = :status,
                            image_url = COALESCE(:imageUrl, image_url),
                            error_code = :errorCode,
                            error_message = :errorMessage,
                            completed_at = CASE WHEN :completed THEN CURRENT_TIMESTAMP ELSE completed_at END,
                            updated_at = CURRENT_TIMESTAMP
                        WHERE id = :id
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public Optional<ImageGenerationTaskRecord> findById(long id) {
        List<ImageGenerationTaskRecord> records = jdbcTemplate.query(
                """
                        SELECT *
                        FROM image_generation_task
                        WHERE id = :id
                        """,
                Map.of("id", id),
                this::mapRow
        );
        return records.stream().findFirst();
    }

    private boolean isTerminal(ImageGenerationStatus status) {
        return status == ImageGenerationStatus.SUCCEEDED
                || status == ImageGenerationStatus.FAILED
                || status == ImageGenerationStatus.CANCELED
                || status == ImageGenerationStatus.UNKNOWN;
    }

    private ImageGenerationTaskRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new ImageGenerationTaskRecord(
                rs.getLong("id"),
                rs.getLong("user_id"),
                nullableLong(rs, "source_message_id"),
                ModelProvider.valueOf(rs.getString("provider")),
                rs.getString("model_name"),
                rs.getString("provider_task_id"),
                ImageGenerationStatus.valueOf(rs.getString("status")),
                rs.getString("prompt"),
                rs.getString("negative_prompt"),
                rs.getString("image_url"),
                rs.getString("requested_size"),
                rs.getString("error_code"),
                rs.getString("error_message"),
                DbTime.getOffsetDateTime(rs, "submitted_at"),
                DbTime.getOffsetDateTime(rs, "completed_at"),
                DbTime.getOffsetDateTime(rs, "created_at"),
                DbTime.getOffsetDateTime(rs, "updated_at")
        );
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
