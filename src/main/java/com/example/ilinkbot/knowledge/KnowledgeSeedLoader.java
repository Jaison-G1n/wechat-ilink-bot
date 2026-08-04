package com.example.ilinkbot.knowledge;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/** 启动时导入 src/main/resources/knowledge/ 下的规则文档（checksum 幂等）。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KnowledgeSeedLoader implements ApplicationRunner {

    private static final String KNOWLEDGE_ROOT = "classpath:knowledge/";

    private final KnowledgeIngestionService ingestionService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            Resource[] resources = new PathMatchingResourcePatternResolver()
                    .getResources(KNOWLEDGE_ROOT + "**/*.md");
            for (Resource resource : resources) {
                KnowledgePackage knowledgePackage = packageOf(resource);
                if (knowledgePackage == null) {
                    continue;
                }
                Path tempFile = writeTemp(resource);
                ingestionService.ingestMarkdown(tempFile, knowledgePackage,
                        resource.getFilename(), List.of(knowledgePackage.name().toLowerCase()),
                        "classpath:knowledge/" + resource.getFilename());
                log.info("knowledge seed loaded package={} file={}", knowledgePackage, resource.getFilename());
            }
        } catch (Exception exception) {
            log.warn("knowledge seed load failed exceptionType={}", exception.getClass().getSimpleName());
        }
    }

    private KnowledgePackage packageOf(Resource resource) {
        String path = resource.getFilename() == null ? "" : resource.getFilename();
        String url = "";
        try {
            url = resource.getURL().getPath();
        } catch (IOException ignored) {
            // 忽略
        }
        if (path.contains("health-safety") || url.contains("health-safety")) {
            return KnowledgePackage.HEALTH_SAFETY;
        }
        if (path.contains("recipe-ingredient") || url.contains("recipe-ingredient")) {
            return KnowledgePackage.RECIPE_INGREDIENT;
        }
        if (path.contains("xiaohongshu-content") || url.contains("xiaohongshu-content")) {
            return KnowledgePackage.XIAOHONGSHU_CONTENT;
        }
        if (path.contains("brand-voice") || url.contains("brand-voice")) {
            return KnowledgePackage.BRAND_VOICE;
        }
        if (path.contains("content-analytics") || url.contains("content-analytics")) {
            return KnowledgePackage.CONTENT_ANALYTICS;
        }
        return null;
    }

    private Path writeTemp(Resource resource) throws IOException {
        Path tempFile = Files.createTempFile("knowledge-", ".md");
        try (InputStream inputStream = resource.getInputStream()) {
            Files.write(tempFile, inputStream.readAllBytes());
        }
        return tempFile;
    }
}
