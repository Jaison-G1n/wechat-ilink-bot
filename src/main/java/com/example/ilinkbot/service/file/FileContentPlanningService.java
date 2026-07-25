package com.example.ilinkbot.service.file;

import com.example.ilinkbot.db.model.UserHealthProfileRecord;
import com.example.ilinkbot.db.repository.ExerciseEnergyLedgerRepository;
import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.model.file.FileGenerationPlan;
import com.example.ilinkbot.model.file.FileSection;
import com.example.ilinkbot.model.file.FileStyle;
import com.example.ilinkbot.model.file.FileTable;
import com.example.ilinkbot.service.chat.ChatService;
import com.example.ilinkbot.service.exercise.UserHealthProfileService;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class FileContentPlanningService {

    private static final String SYSTEM_PROMPT = """
            你是文件内容规划器。根据用户要求写出可直接交付的完整内容，只输出一行JSON，不要Markdown代码块或解释。
            JSON格式：
            {"format":"DOCX|XLSX|PDF|TXT|MD","fileName":"不含路径的文件名","title":"标题","author":"作者",
             "fontName":"Microsoft YaHei","titleFontSize":18,"bodyFontSize":12,
             "sections":[{"heading":"章节标题","content":"完整正文"}],
             "tables":[{"title":"表格标题","headers":["列名"],"rows":[["数据"]]}]}
            必须生成完整正文，不要只写提纲。用户未指定格式时默认DOCX；要求表格或 Excel 时使用XLSX。
            """;

    private final ChatService chatService;
    private final ObjectMapper objectMapper;
    private final BotUserResolver userResolver;
    private final UserHealthProfileService profileService;
    private final ExerciseEnergyLedgerRepository ledgerRepository;

    public FileContentPlanningService(
            ChatService chatService, ObjectMapper objectMapper,
            BotUserResolver userResolver,
            UserHealthProfileService profileService,
            ExerciseEnergyLedgerRepository ledgerRepository) {
        this.chatService = chatService;
        this.objectMapper = objectMapper;
        this.userResolver = userResolver;
        this.profileService = profileService;
        this.ledgerRepository = ledgerRepository;
    }

    /** 调用大模型并解析文件生成计划。*/
    public FileGenerationPlan plan(String userId, String userRequest) throws IOException {
        long startedAt = System.nanoTime();
        log.info("流程=文件生成 步骤=调用大模型规划文件 请求字符数={}", userRequest.length());

        // 查询数据库中的用户真实数据
        String userContext = buildUserContext(userId);
        String enrichedRequest = userRequest;
        if (!userContext.isEmpty()) {
            enrichedRequest = userRequest + "\n\n" + userContext;
            log.info("流程=文件生成 步骤=附加用户真实数据上下文 上下文长度={}", userContext.length());
        }

        String response = chatService.planFile(enrichedRequest, SYSTEM_PROMPT);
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

    /** 查询数据库并构建用户真实数据上下文。*/
    private String buildUserContext(String ilinkUserId) {
        StringBuilder sb = new StringBuilder();
        sb.append("【以下是该用户在数据库中的真实信息，请基于这些真实数据生成文件内容，不要编造】\n");
        try {
            long databaseUserId = userResolver.requireDatabaseUserId(ilinkUserId);
            // 健康档案
            profileService.findByUserId(databaseUserId).ifPresent(profile -> {
                sb.append("健康档案：体重").append(profile.weightKg()).append("kg");
                if (profile.heightCm() != null) sb.append("，身高").append(profile.heightCm()).append("cm");
                if (profile.age() != null) sb.append("，年龄").append(profile.age()).append("岁");
                if (profile.gender() != null) sb.append("，性别").append("MALE".equals(profile.gender()) ? "男" : "女");
                if (profile.activityLevel() != null) sb.append("，活动水平：").append(readableActivity(profile.activityLevel()));
                if (profile.goal() != null) sb.append("，目标：").append(readableGoal(profile.goal()));
                sb.append("\n");
            });
            // 今日运动汇总
            String today = LocalDate.now().toString();
            var summary = ledgerRepository.sumByUserIdAndDate(databaseUserId, today);
            if (summary.plannedCalories() > 0 || summary.actualCalories() > 0) {
                sb.append("今日运动汇总：计划消耗").append(formatDouble(summary.plannedCalories()))
                        .append("kcal，实际消耗").append(formatDouble(summary.actualCalories())).append("kcal\n");
            }
        } catch (RuntimeException e) {
            log.warn("读取用户真实数据失败，将仅基于用户请求生成", e);
        }
        return sb.toString();
    }

    private String readableActivity(String value) {
        if (value == null) return "未知";
        return switch (value) {
            case "SEDENTARY" -> "久坐";
            case "LIGHTLY_ACTIVE" -> "轻度活动";
            case "MODERATELY_ACTIVE" -> "中度活动";
            case "VERY_ACTIVE" -> "积极活动";
            case "EXTREMELY_ACTIVE", "EXTRA_ACTIVE" -> "高强度活动";
            default -> value;
        };
    }

    private String readableGoal(String value) {
        if (value == null) return "未知";
        return switch (value) {
            case "FAT_LOSS" -> "减脂";
            case "MAINTAIN", "MAINTENANCE" -> "保持";
            case "MUSCLE_GAIN", "WEIGHT_GAIN" -> "增肌";
            default -> value;
        };
    }

    private String formatDouble(double value) {
        return value == (long) value ? String.valueOf((long) value) : String.format("%.1f", value);
    }

    // ===== 以下方法保持不变 =====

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