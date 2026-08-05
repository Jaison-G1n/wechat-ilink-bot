package com.example.ilinkbot.knowledge;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** SQLite FTS5 本地检索：只检索 ACTIVE 文档，按包过滤、tags 过滤、topK 与字符预算。 */
@Component
@RequiredArgsConstructor
public class FtsKnowledgeRetriever implements KnowledgeRetriever {

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final KnowledgeChunkRepository chunkRepository;

    @Override
    public KnowledgeContext retrieve(KnowledgeQuery query) {
        if (query == null || query.knowledgePackage() == null || !StringUtils.hasText(query.keywords())) {
            return KnowledgeContext.empty(query);
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("package", query.knowledgePackage().name())
                .addValue("topK", query.topK())
                .addValue("now", Instant.now().toString());
        StringBuilder sql;
        String keywords = query.keywords().trim();
        boolean useFts = keywords.length() >= 3;
        if (useFts) {
            // trigram 分词支持中文子串检索
            sql = new StringBuilder("""
                    SELECT c.chunk_id FROM knowledge_chunk_fts f
                    JOIN knowledge_chunk c ON c.chunk_id = f.chunk_id
                    JOIN knowledge_document d ON d.document_id = c.document_id
                    WHERE knowledge_chunk_fts MATCH :match
                      AND f.knowledge_package = :package
                      AND d.review_status = 'ACTIVE'
                      AND (d.effective_from IS NULL OR d.effective_from <= :now)
                      AND (d.effective_to IS NULL OR d.effective_to >= :now)
                    """);
            params.addValue("match", matchExpression(keywords));
        } else {
            // 短关键词（如两字中文）走 LIKE 兜底
            sql = new StringBuilder("""
                    SELECT c.chunk_id FROM knowledge_chunk c
                    JOIN knowledge_document d ON d.document_id = c.document_id
                    WHERE (c.content LIKE :like OR c.heading LIKE :like)
                      AND d.knowledge_package = :package
                      AND d.review_status = 'ACTIVE'
                      AND (d.effective_from IS NULL OR d.effective_from <= :now)
                      AND (d.effective_to IS NULL OR d.effective_to >= :now)
                    """);
            params.addValue("like", "%" + keywords + "%");
        }
        if (query.tags() != null && !query.tags().isEmpty()) {
            for (int i = 0; i < query.tags().size(); i++) {
                String tag = query.tags().get(i);
            sql.append(" AND c.tags LIKE :tag").append(i);
                params.addValue("tag" + i, "%\"" + tag + "\"%");
            }
        }
        sql.append(useFts ? " ORDER BY rank" : " ORDER BY c.chunk_id").append(" LIMIT :topK");
        List<Long> chunkIds = jdbcTemplate.queryForList(sql.toString(), params, Long.class);
        if (chunkIds.isEmpty()) {
            return KnowledgeContext.empty(query);
        }

        List<KnowledgeChunk> chunks = new ArrayList<>();
        Map<String, KnowledgeCitation> citations = new LinkedHashMap<>();
        int budget = query.maxCharacters() > 0 ? query.maxCharacters() : 4000;
        int used = 0;
        String previousContent = null;
        for (Long chunkId : chunkIds) {
            KnowledgeChunk chunk = chunkRepository.findById(chunkId).orElse(null);
            if (chunk == null) {
                continue;
            }
            // 同一文档相邻重复片段去重
            if (chunk.content().equals(previousContent)) {
                continue;
            }
            previousContent = chunk.content();
            used += chunk.content().length();
            if (used > budget) {
                break;
            }
            chunks.add(chunk);
            KnowledgeDocument document = documentOf(chunk.documentId());
            if (document != null) {
                citations.put(document.documentId() + ":" + chunk.chunkId(),
                        new KnowledgeCitation(document.documentId(), chunk.chunkId(), document.title(),
                                document.knowledgePackage().name(), snippet(chunk.content())));
            }
        }
        if (chunks.isEmpty()) {
            return KnowledgeContext.empty(query);
        }
        return new KnowledgeContext(false, chunks, List.copyOf(citations.values()), query);
    }

    private KnowledgeDocument documentOf(long documentId) {
        List<KnowledgeDocument> rows = jdbcTemplate.query(
                "SELECT * FROM knowledge_document WHERE document_id = :documentId",
                new MapSqlParameterSource("documentId", documentId),
                (rs, rowNum) -> new KnowledgeDocument(
                        rs.getLong("document_id"),
                        rs.getString("title"),
                        KnowledgePackage.valueOf(rs.getString("knowledge_package")),
                        rs.getInt("version"),
                        rs.getString("source_type"),
                        rs.getString("source_reference"),
                        rs.getString("review_status"),
                        KnowledgeDocumentRepository.parseInstant(rs.getString("effective_from")),
                        KnowledgeDocumentRepository.parseInstant(rs.getString("effective_to")),
                        KnowledgeDocumentRepository.fromJsonList(rs.getString("tags")),
                        rs.getString("checksum"),
                        Instant.parse(rs.getString("created_at")),
                        Instant.parse(rs.getString("updated_at"))));
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** FTS5 查询表达式：多关键词用 AND。 */
    private String matchExpression(String keywords) {
        String[] parts = keywords.trim().split("\\s+");
        List<String> terms = new ArrayList<>();
        for (String part : parts) {
            String quoted = part.replace("\"", "");
            if (!quoted.isBlank()) {
                terms.add("\"" + quoted + "\"");
            }
        }
        return terms.isEmpty() ? "\"\"" : String.join(" AND ", terms);
    }

    private String snippet(String content) {
        if (content == null) {
            return "";
        }
        return content.length() <= 500 ? content : content.substring(0, 500) + "…";
    }
}
