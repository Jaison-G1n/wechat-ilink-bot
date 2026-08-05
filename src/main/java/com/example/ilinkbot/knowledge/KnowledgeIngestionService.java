package com.example.ilinkbot.knowledge;

import com.example.ilinkbot.context.ClockProvider;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Markdown 知识导入：按二级标题分块，checksum 幂等，事务内写入并同步 FTS 索引。 */
@Service
@RequiredArgsConstructor
public class KnowledgeIngestionService {

    private static final Pattern HEADING = Pattern.compile("(?m)^##\\s+(.+)$");

    private final KnowledgeDocumentRepository documentRepository;
    private final KnowledgeChunkRepository chunkRepository;
    private final ClockProvider clockProvider;
    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Transactional
    public KnowledgeDocument ingestMarkdown(Path file, KnowledgePackage knowledgePackage,
            String title, List<String> tags, String sourceReference) {
        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalArgumentException("cannot read knowledge file: " + file, exception);
        }
        String checksum = sha256(content);
        var existing = documentRepository.findActiveByChecksum(checksum);
        if (existing.isPresent()) {
            return existing.get();
        }
        Instant now = clockProvider.now();
        KnowledgeDocument document = documentRepository.insert(new KnowledgeDocument(
                0, title, knowledgePackage, 1, "MARKDOWN", sourceReference, "ACTIVE",
                null, null, tags, checksum, now, now));
        List<String> sections = splitSections(content);
        for (int index = 0; index < sections.size(); index++) {
            String[] parts = sections.get(index).split("\n", 2);
            String heading = parts[0].trim();
            String body = parts.length > 1 ? parts[1].trim() : "";
            if (body.isBlank()) {
                continue;
            }
            chunkRepository.insert(new KnowledgeChunk(
                    0, document.documentId(), index, heading, body, tags,
                    Math.max(1, body.length() / 2), now));
            syncFtsInsert(document.documentId(), index, heading, body, tags);
        }
        return document;
    }

    @Transactional
    public void deleteDocument(long documentId) {
        List<Long> chunkIds = chunkRepository.findByDocument(documentId).stream()
                .map(KnowledgeChunk::chunkId).toList();
        if (!chunkIds.isEmpty()) {
            jdbcTemplate.update(
                    "DELETE FROM knowledge_chunk_fts WHERE rowid IN (:ids)",
                    new MapSqlParameterSource("ids", chunkIds));
        }
        jdbcTemplate.update("DELETE FROM knowledge_chunk WHERE document_id = :id",
                new MapSqlParameterSource("id", documentId));
        jdbcTemplate.update("DELETE FROM knowledge_document WHERE document_id = :id",
                new MapSqlParameterSource("id", documentId));
    }

    private void syncFtsInsert(long documentId, int chunkIndex, String heading, String body, List<String> tags) {
        jdbcTemplate.update("""
                INSERT INTO knowledge_chunk_fts(rowid, chunk_id, content, heading, tags, knowledge_package)
                SELECT c.chunk_id, c.chunk_id, c.content, c.heading, c.tags, d.knowledge_package
                FROM knowledge_chunk c JOIN knowledge_document d ON d.document_id = c.document_id
                WHERE c.document_id = :documentId AND c.chunk_index = :chunkIndex
                """, new MapSqlParameterSource("documentId", documentId).addValue("chunkIndex", chunkIndex));
    }

    /** 按 "## 标题" 拆分 Markdown，保留标题行。 */
    private List<String> splitSections(String content) {
        Matcher matcher = HEADING.matcher(content);
        List<String> sections = new ArrayList<>();
        int lastEnd = 0;
        while (matcher.find()) {
            if (matcher.start() > 0) {
                sections.add(content.substring(lastEnd, matcher.start()).trim());
            }
            lastEnd = matcher.start();
        }
        if (lastEnd < content.length()) {
            sections.add(content.substring(lastEnd).trim());
        }
        return sections.stream().filter(section -> !section.isBlank()).toList();
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
