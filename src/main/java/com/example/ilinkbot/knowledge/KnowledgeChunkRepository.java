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

@Repository
@RequiredArgsConstructor
public class KnowledgeChunkRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public KnowledgeChunk insert(KnowledgeChunk chunk) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO knowledge_chunk
                    (document_id, chunk_index, heading, content, tags, token_estimate, created_at)
                VALUES
                    (:documentId, :chunkIndex, :heading, :content, :tags, :tokenEstimate, :createdAt)
                RETURNING *
                """, params(chunk), (rs, rowNum) -> mapRow(rs));
    }

    public List<KnowledgeChunk> findByDocument(long documentId) {
        return jdbcTemplate.query(
                "SELECT * FROM knowledge_chunk WHERE document_id = :documentId ORDER BY chunk_index",
                new MapSqlParameterSource("documentId", documentId), (rs, rowNum) -> mapRow(rs));
    }

    public Optional<KnowledgeChunk> findById(long chunkId) {
        List<KnowledgeChunk> rows = jdbcTemplate.query(
                "SELECT * FROM knowledge_chunk WHERE chunk_id = :chunkId",
                new MapSqlParameterSource("chunkId", chunkId), (rs, rowNum) -> mapRow(rs));
        return rows.stream().findFirst();
    }

    private MapSqlParameterSource params(KnowledgeChunk chunk) {
        return new MapSqlParameterSource()
                .addValue("documentId", chunk.documentId())
                .addValue("chunkIndex", chunk.chunkIndex())
                .addValue("heading", chunk.heading())
                .addValue("content", chunk.content())
                .addValue("tags", KnowledgeDocumentRepository.toJson(chunk.tags()))
                .addValue("tokenEstimate", chunk.tokenEstimate())
                .addValue("createdAt", chunk.createdAt().toString());
    }

    private KnowledgeChunk mapRow(ResultSet rs) throws SQLException {
        return new KnowledgeChunk(
                rs.getLong("chunk_id"),
                rs.getLong("document_id"),
                rs.getInt("chunk_index"),
                rs.getString("heading"),
                rs.getString("content"),
                KnowledgeDocumentRepository.fromJsonList(rs.getString("tags")),
                rs.getInt("token_estimate"),
                Instant.parse(rs.getString("created_at")));
    }
}
