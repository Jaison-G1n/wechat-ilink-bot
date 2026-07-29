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
import org.springframework.stereotype.Service;

@Service
public class FileContentPlanningService {

    private static final String SYSTEM_PROMPT = """
            Create a complete deliverable document from the user's request.
            Return one JSON object only with format, fileName, title, author, sections, and tables.
            """;

    private final ChatService chatService;
    private final ObjectMapper objectMapper;

    public FileContentPlanningService(ChatService chatService, ObjectMapper objectMapper) {
        this.chatService = chatService;
        this.objectMapper = objectMapper;
    }

    public FileGenerationPlan plan(String userId, String userRequest) throws IOException {
        try {
            JsonNode json = objectMapper.readTree(stripCodeFence(chatService.planFile(userRequest, SYSTEM_PROMPT)));
            return new FileGenerationPlan(
                    FileFormat.from(json.path("format").asText(inferFormat(userRequest).name())),
                    json.path("fileName").asText(""),
                    json.path("title").asText("Generated document"),
                    json.path("author").asText("Tech Digest Bot"),
                    sections(json.path("sections")),
                    tables(json.path("tables")),
                    new FileStyle(json.path("fontName").asText("Microsoft YaHei"),
                            json.path("titleFontSize").asInt(18), json.path("bodyFontSize").asInt(12)),
                    userRequest);
        } catch (RuntimeException exception) {
            throw new IOException("The model returned an invalid file plan", exception);
        }
    }

    private List<FileSection> sections(JsonNode node) {
        List<FileSection> values = new ArrayList<>();
        if (node.isArray()) node.forEach(item -> values.add(new FileSection(
                item.path("heading").asText(""), item.path("content").asText(""))));
        return values;
    }

    private List<FileTable> tables(JsonNode node) {
        List<FileTable> values = new ArrayList<>();
        if (!node.isArray()) return values;
        node.forEach(item -> {
            List<String> headers = new ArrayList<>();
            item.path("headers").forEach(value -> headers.add(value.asText("")));
            List<List<String>> rows = new ArrayList<>();
            item.path("rows").forEach(row -> {
                List<String> valuesInRow = new ArrayList<>();
                row.forEach(value -> valuesInRow.add(value.asText("")));
                rows.add(valuesInRow);
            });
            values.add(new FileTable(item.path("title").asText(""), headers, rows));
        });
        return values;
    }

    private FileFormat inferFormat(String text) {
        String value = text == null ? "" : text.toLowerCase();
        if (value.contains("excel") || value.contains("xlsx")) return FileFormat.XLSX;
        if (value.contains("pdf")) return FileFormat.PDF;
        if (value.contains("markdown") || value.contains(".md")) return FileFormat.MD;
        if (value.contains("txt")) return FileFormat.TXT;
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
}
