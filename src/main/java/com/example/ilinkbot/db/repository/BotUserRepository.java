package com.example.ilinkbot.db.repository;

import com.example.ilinkbot.db.enums.BotUserStatus;
import com.example.ilinkbot.db.model.BotUserRecord;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class BotUserRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public Optional<BotUserRecord> findById(long id) {
        List<BotUserRecord> users = jdbcTemplate.query(
                """
                        SELECT *
                        FROM bot_user
                        WHERE id = :id
                        """,
                Map.of("id", id),
                this::mapRow
        );
        return users.stream().findFirst();
    }

    public Optional<BotUserRecord> findByIlinkUserId(String ilinkUserId) {
        List<BotUserRecord> users = jdbcTemplate.query(
                """
                        SELECT *
                        FROM bot_user
                        WHERE ilink_user_id = :ilinkUserId
                        """,
                Map.of("ilinkUserId", ilinkUserId),
                this::mapRow
        );
        return users.stream().findFirst();
    }

    public List<BotUserRecord> findAll() {
        return jdbcTemplate.query("SELECT * FROM bot_user ORDER BY id", this::mapRow);
    }

    public BotUserRecord upsertSeen(String ilinkUserId, String nickname) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("ilinkUserId", ilinkUserId)
                .addValue("nickname", nickname);

        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO bot_user (ilink_user_id, nickname, last_seen_at, updated_at)
                        VALUES (:ilinkUserId, :nickname, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                        ON CONFLICT (ilink_user_id) DO UPDATE
                        SET nickname = COALESCE(EXCLUDED.nickname, bot_user.nickname),
                            last_seen_at = CURRENT_TIMESTAMP,
                            updated_at = CURRENT_TIMESTAMP
                        RETURNING *
                        """,
                params,
                this::mapRow
        );
    }

    public void updatePreferredVoice(String ilinkUserId, String voiceId) {
        jdbcTemplate.update(
                """
                UPDATE bot_user
                SET preferred_voice_id = :voiceId,
                    updated_at = CURRENT_TIMESTAMP
                WHERE ilink_user_id = :ilinkUserId
                """,
                Map.of(
                        "ilinkUserId", ilinkUserId,
                        "voiceId", voiceId
                )
        );
    }

    public Optional<String> findPreferredVoiceByIlinkUserId(String ilinkUserId) {
        List<String> voices = jdbcTemplate.query(
                """
                SELECT preferred_voice_id
                FROM bot_user
                WHERE ilink_user_id = :ilinkUserId
                """,
                Map.of("ilinkUserId", ilinkUserId),
                (rs, rowNum) -> rs.getString("preferred_voice_id")
        );
        return voices.stream()
                .filter(Objects::nonNull)
                .findFirst();
    }

    private BotUserRecord mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new BotUserRecord(
                rs.getLong("id"),
                rs.getString("ilink_user_id"),
                rs.getString("nickname"),
                BotUserStatus.valueOf(rs.getString("status")),
                DbTime.getOffsetDateTime(rs, "first_seen_at"),
                DbTime.getOffsetDateTime(rs, "last_seen_at"),
                DbTime.getOffsetDateTime(rs, "created_at"),
                DbTime.getOffsetDateTime(rs, "updated_at"),
                rs.getString("preferred_voice_id")
        );
    }
}
