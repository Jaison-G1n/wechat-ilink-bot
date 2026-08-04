package com.example.ilinkbot.db.repository.content;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** 草稿修改/审核历史（USER / MODEL_REGENERATION / SYSTEM_VALIDATION）。 */
@Repository
@RequiredArgsConstructor
public class DraftRevisionRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public void insert(long draftId, long userId, String fieldName, String oldValue, String newValue,
            String changeSource) {
        jdbcTemplate.update("""
                INSERT INTO draft_revision
                    (draft_id, user_id, field_name, old_value, new_value, change_source, created_at)
                VALUES
                    (:draftId, :userId, :fieldName, :oldValue, :newValue, :changeSource, :now)
                """, new MapSqlParameterSource("draftId", draftId)
                .addValue("userId", userId)
                .addValue("fieldName", fieldName)
                .addValue("oldValue", oldValue == null ? "" : oldValue)
                .addValue("newValue", newValue == null ? "" : newValue)
                .addValue("changeSource", changeSource)
                .addValue("now", java.time.Instant.now().toString()));
    }
}
