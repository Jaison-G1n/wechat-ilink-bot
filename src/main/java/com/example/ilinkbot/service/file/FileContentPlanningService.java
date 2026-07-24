package com.example.ilinkbot.service.file;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.FileSection;
import com.example.ilinkbot.model.file.FileStyle;
import com.example.ilinkbot.model.file.FileTable;
import com.example.ilinkbot.service.chat.ChatService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 使用文本大模型把自然语言文件需求整理为稳定的结构化计划。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FileContentPlanningService {

    private static final String SYSTEM_PROMPT = """
            你是文件内容规划器。根据用户要求写出可直接交付的完整内容，只输出一行 JSON，不要 Markdown 代码块或解释。
            JSON 格式：
            {"format":"DOCX|XLSX|PDF|TXT|MD","fileName":"不含路径的文件名","title":"标题","author":"作者",
             "fontName":"Microsoft YaHei","titleFontSize":18,"bodyFontSize":12,
             "sections":[{"heading":"章节标题","content":"完整正文"}],
             "tables":[{"title":"表格标题","headers":["列名"],"rows":[["数据"]]}]}
            必须生成完整正文，不要只写提纲。用户未指定格式时默认 DOCX；要求表格或 Excel 时使用 XLSX。
            """;

    private final ChatService chatService;
    private final ObjectMapper objectMapper;

    /** 调用大模型并解析文件生成计划。 */
    public FileGenerationPlan plan(String userRequest) throws IOException {
        long startedAt = System.nanoTime();
        log.info("流程=文件生成 步骤=调用大模型规划文件 请求字符数={}", userRequest.length());
        String response = chatService.planFile(userRequest, SYSTEM_PROMPT);
        try {
            JsonNode json = objectMapper.readTree(stripCodeFence(response));
            FileFormat format = FileFormat.from(json.path("format").asText(inferFormat(userRequest).name()));
            FileGenerationPlan plan = new FileGenerationPlan(
                    format,
                    json.path("fileName").asText(""),
                    json.path("title").asText("机器人生成文件"),
                    json.path("author").asText("ClawBot"),
                    parseSections(json.path("sections")),
                    parseTables(json.path("tables")),
                    new FileStyle(json.path("fontName").asText("Microsoft YaHei"),
                            json.path("titleFontSize").asInt(18), json.path("bodyFontSize").asInt(12)),
                    userRequest
            );
            log.info("流程=文件生成 步骤=文件计划完成 格式={} 文件名={} 耗时={}ms",
                    plan.format(), plan.fileName(), elapsedMillis(startedAt));
            return plan;
        } catch (RuntimeException e) {
            throw new IOException("大模型返回的文件计划不是有效 JSON", e);
        }
    }

    private List<FileSection> parseSections(JsonNode node) {
        List<FileSection> values = new ArrayList<>();
        if (node.isArray()) node.forEach(item -> {
            String heading = item.path("heading").asText("");
            String content = item.path("content").asText("");
            if (!heading.isBlank() || !content.isBlank()) values.add(new FileSection(heading, content));
        });
        return values;
    }

    private List<FileTable> parseTables(JsonNode node) {
        List<FileTable> values = new ArrayList<>();
        if (!node.isArray()) return values;
        node.forEach(item -> {
            List<String> headers = new ArrayList<>();
            item.path("headers").forEach(value -> headers.add(value.asText("")));
            List<List<String>> rows = new ArrayList<>();
            item.path("rows").forEach(rowNode -> {
                List<String> row = new ArrayList<>();
                rowNode.forEach(value -> row.add(value.asText("")));
                rows.add(row);
            });
            if (!headers.isEmpty() || !rows.isEmpty()) values.add(new FileTable(item.path("title").asText(""), headers, rows));
        });
        return values;
    }

    private FileFormat inferFormat(String text) {
        String value = text == null ? "" : text.toLowerCase();
        if (value.contains("excel") || value.contains("xlsx") || value.contains("表格")) return FileFormat.XLSX;
        if (value.contains("pdf")) return FileFormat.PDF;
        if (value.contains("markdown") || value.contains(".md")) return FileFormat.MD;
        if (value.contains("txt") || value.contains("纯文本")) return FileFormat.TXT;
        return FileFormat.DOCX;
    }

    private String stripCodeFence(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (!trimmed.startsWith("```")) return trimmed;
        int firstLineEnd = trimmed.indexOf('\n');
        int closingFence = trimmed.lastIndexOf("```");
        return firstLineEnd >= 0 && closingFence > firstLineEnd
                ? trimmed.substring(firstLineEnd + 1, closingFence).trim() : trimmed;
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
