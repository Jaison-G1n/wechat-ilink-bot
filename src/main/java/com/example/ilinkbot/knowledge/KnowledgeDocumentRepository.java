package com.example.ilinkbot.knowledge;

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
public class KnowledgeDocumentRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public KnowledgeDocument insert(KnowledgeDocument document) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO knowledge_document
                    (title, knowledge_package, version, source_type, source_reference, review_status,
                     effective_from, effective_to, tags, checksum, created_at, updated_at)
                VALUES
                    (:title, :knowledgePackage, :version, :sourceType, :sourceReference, :reviewStatus,
                     :effectiveFrom, :effectiveTo, :tags, :checksum, :createdAt, :updatedAt)
                RETURNING *
                """, params(document), (rs, rowNum) -> mapRow(rs));
    }

    public Optional<KnowledgeDocument> findActiveByChecksum(String checksum) {
        List<KnowledgeDocument> rows = jdbcTemplate.query(
                "SELECT * FROM knowledge_document WHERE checksum = :checksum AND review_status = 'ACTIVE'",
                new MapSqlParameterSource("checksum", checksum), (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    private MapSqlParameterSource params(KnowledgeDocument document) {
        Instant now = Instant.now();
        return new MapSqlParameterSource()
                .addValue("title", document.title())
                .addValue("knowledgePackage", document.knowledgePackage().name())
                .addValue("version", document.version())
                .addValue("sourceType", document.sourceType())
                .addValue("sourceReference", document.sourceReference())
                .addValue("reviewStatus", document.reviewStatus())
                .addValue("effectiveFrom", document.effectiveFrom() == null ? null : document.effectiveFrom().toString())
                .addValue("effectiveTo", document.effectiveTo() == null ? null : document.effectiveTo().toString())
                .addValue("tags", toJson(document.tags()))
                .addValue("checksum", document.checksum())
                .addValue("createdAt", (document.createdAt() == null ? now : document.createdAt()).toString())
                .addValue("updatedAt", (document.updatedAt() == null ? now : document.updatedAt()).toString());
    }

    private KnowledgeDocument mapRow(ResultSet rs) throws SQLException {
        return new KnowledgeDocument(
                rs.getLong("document_id"),
                rs.getString("title"),
                KnowledgePackage.valueOf(rs.getString("knowledge_package")),
                rs.getInt("version"),
                rs.getString("source_type"),
                rs.getString("source_reference"),
                rs.getString("review_status"),
                parseInstant(rs.getString("effective_from")),
                parseInstant(rs.getString("effective_to")),
                fromJsonList(rs.getString("tags")),
                rs.getString("checksum"),
                Instant.parse(rs.getString("created_at")),
                Instant.parse(rs.getString("updated_at")));
    }

    static String toJson(Object value) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value);
        } catch (Exception exception) {
            return "[]";
        }
    }

    static List<String> fromJsonList(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(value,
                    new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {
                    });
        } catch (Exception exception) {
            return List.of();
        }
    }

    static Instant parseInstant(String value) {
        return StringUtils.hasText(value) ? Instant.parse(value) : null;
    }
}
