package com.example.ilinkbot.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class FtsKnowledgeRetrieverTests {

    @TempDir
    Path tempDir;

    private KnowledgeIngestionService ingestion;
    private FtsKnowledgeRetriever retriever;
    private NamedParameterJdbcTemplate jdbc;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "knowledge.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        jdbc = SkillRuntimeTestSupport.jdbc(dataSource);
        var mapper = SkillRuntimeTestSupport.mapper();
        ClockProvider clock = SkillRuntimeTestSupport.clock();
        KnowledgeDocumentRepository documentRepository = new KnowledgeDocumentRepository(jdbc);
        KnowledgeChunkRepository chunkRepository = new KnowledgeChunkRepository(jdbc);
        ingestion = new KnowledgeIngestionService(documentRepository, chunkRepository, clock, jdbc);
        retriever = new FtsKnowledgeRetriever(jdbc, chunkRepository);
    }

    @Test
    void markdownImportIsRetrievableWithCitation() throws Exception {
        Path file = tempDir.resolve("rules.md");
        Files.writeString(file, "## 库存语义\n生成菜单不扣减库存。\n## 预算调整\n超预算最多调整两次。");
        KnowledgeDocument document = ingestion.ingestMarkdown(file, KnowledgePackage.RECIPE_INGREDIENT,
                "rules", List.of("recipe"), "test/rules.md");
        assertThat(document.documentId()).isGreaterThan(0);

        KnowledgeContext context = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.RECIPE_INGREDIENT, "库存", List.of(), 3, 4000));
        assertThat(context.empty()).isFalse();
        assertThat(context.chunks()).isNotEmpty();
        KnowledgeCitation citation = context.citations().get(0);
        assertThat(citation.documentId()).isEqualTo(document.documentId());
        assertThat(citation.chunkId()).isGreaterThan(0);
        assertThat(citation.knowledgePackage()).isEqualTo("RECIPE_INGREDIENT");
    }

    @Test
    void packageFilterLimitsResults() throws Exception {
        Path file = tempDir.resolve("rules.md");
        Files.writeString(file, "## 标题\n标题简洁明确。");
        ingestion.ingestMarkdown(file, KnowledgePackage.XIAOHONGSHU_CONTENT,
                "rules", List.of(), "test/rules.md");

        KnowledgeContext wrongPackage = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.BRAND_VOICE, "标题", List.of(), 3, 4000));
        assertThat(wrongPackage.empty()).isTrue();
        KnowledgeContext rightPackage = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.XIAOHONGSHU_CONTENT, "标题", List.of(), 3, 4000));
        assertThat(rightPackage.empty()).isFalse();
    }

    @Test
    void retiredAndEffectiveDateFilteredOut() throws Exception {
        Path file = tempDir.resolve("rules.md");
        Files.writeString(file, "## 复盘维度\n覆盖标题与正文结构。");
        KnowledgeDocument document = ingestion.ingestMarkdown(file, KnowledgePackage.CONTENT_ANALYTICS,
                "rules", List.of(), "test/rules.md");

        jdbc.update("UPDATE knowledge_document SET review_status = 'RETIRED' WHERE document_id = :id",
                new MapSqlParameterSource("id", document.documentId()));
        assertThat(retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.CONTENT_ANALYTICS, "复盘", List.of(), 3, 4000)).empty()).isTrue();

        jdbc.update("UPDATE knowledge_document SET review_status = 'ACTIVE', effective_from = :future WHERE document_id = :id",
                new MapSqlParameterSource("id", document.documentId())
                        .addValue("future", Instant.now().plusSeconds(3600).toString()));
        assertThat(retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.CONTENT_ANALYTICS, "复盘", List.of(), 3, 4000)).empty()).isTrue();
    }

    @Test
    void tagsFilterAndTopKAndBudgetApply() throws Exception {
        Path file = tempDir.resolve("rules.md");
        Files.writeString(file, "## 库存语义\n生成菜单不扣减库存。\n## 预算调整\n超预算最多调整两次。\n## 忌口优先\n忌口优先于口味。");
        ingestion.ingestMarkdown(file, KnowledgePackage.RECIPE_INGREDIENT,
                "rules", List.of("recipe", "budget"), "test/rules.md");

        KnowledgeContext tagged = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.RECIPE_INGREDIENT, "预算", List.of("budget"), 3, 4000));
        assertThat(tagged.empty()).isFalse();
        KnowledgeContext untagged = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.RECIPE_INGREDIENT, "预算", List.of("not-there"), 3, 4000));
        assertThat(untagged.empty()).isTrue();

        KnowledgeContext top1 = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.RECIPE_INGREDIENT, "预算", List.of(), 1, 4000));
        assertThat(top1.chunks()).hasSize(1);
    }

    @Test
    void ftsIndexStaysConsistentAfterDelete() throws Exception {
        Path file = tempDir.resolve("rules.md");
        Files.writeString(file, "## 库存语义\n生成菜单不扣减库存。");
        KnowledgeDocument document = ingestion.ingestMarkdown(file, KnowledgePackage.RECIPE_INGREDIENT,
                "rules", List.of(), "test/rules.md");
        assertThat(retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.RECIPE_INGREDIENT, "库存", List.of(), 3, 4000)).empty()).isFalse();

        ingestion.deleteDocument(document.documentId());
        assertThat(retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.RECIPE_INGREDIENT, "库存", List.of(), 3, 4000)).empty()).isTrue();
    }

    @Test
    void noResultReturnsEmptyContext() {
        KnowledgeContext context = retriever.retrieve(new KnowledgeQuery(
                KnowledgePackage.HEALTH_SAFETY, "不存在的关键词xyz", List.of(), 3, 4000));
        assertThat(context.empty()).isTrue();
        assertThat(context.chunks()).isEmpty();
        assertThat(context.citations()).isEmpty();
    }
}
