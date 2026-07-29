package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class ContentGenerationService {

    private static final String CONTENT_PROMPT = """
            你是一位小红书美食健身博主的内容助手。根据下面提供的周计划信息和当天日期，生成一条小红书帖子内容。
            请严格按照以下JSON格式输出，不要包含任何额外文字或markdown标记：
            {
              "title": "帖子标题（15字以内，吸引人）",
              "body": "帖子正文（200字以内，口语化、分享感）",
              "topicTags": ["标签1", "标签2", "标签3", "标签4", "标签5"],
              "coverCopy": "封面文案（10字以内）",
              "imagePrompts": [
                "第1张配图的AI绘画提示词（英文，描述画面构图、光线、风格）",
                "第2张配图的AI绘画提示词",
                "第3张配图的AI绘画提示词"
              ],
              "dishSteps": ["步骤1", "步骤2", "步骤3"],
              "nutritionSummary": "营养概要描述",
              "workoutContent": "今日训练内容描述",
              "videoScript": "视频脚本（100字以内）",
              "voiceScript": "口播配音稿（100字以内，自然口语）",
              "storyboard": ["分镜1", "分镜2", "分镜3"],
              "suggestedPublishTime": "建议发布时间 HH:mm",
              "riskWarnings": "内容风险提示，如涉及敏感词、夸大宣传等（无风险则填'无'）"
            }
            """;

    @Qualifier("plainChatClient")
    private final ChatClient chatClient;
    private final NutritionService nutritionService;

    public GenerationResult generateFullContent(WeeklyPlanRecord weekly, DailyContentPlanRecord daily,
            String planDate, String category) {
        String context = buildContext(weekly, planDate, category);
        String raw;
        try {
            raw = chatClient.prompt().user(context).call().content();
        } catch (RuntimeException e) {
            log.error("ContentGeneration AI call failed weeklyPlanId={}", weekly.id(), e);
            throw new ContentException("AI_CALL_FAILED", "content generation AI call failed: " + e.getMessage());
        }
        if (!StringUtils.hasText(raw)) {
            throw new ContentException("AI_RESPONSE_EMPTY", "AI returned empty response");
        }
        AiParsedContent parsed = parseAiResponse(raw);

        // 修复点：调用 NutritionService 重算营养数据覆盖模型输出
        String nutritionDataJson = recalculateNutrition(parsed);

        // 修复点：校验关键字段是否缺失
        List<String> missingFields = validateRequiredFields(parsed);
        boolean fieldsComplete = missingFields.isEmpty();

        return new GenerationResult(parsed, nutritionDataJson, fieldsComplete, missingFields);
    }

    private String buildContext(WeeklyPlanRecord weekly, String planDate, String category) {
        StringBuilder sb = new StringBuilder();
        sb.append("本周饮食计划：").append(weekly.dietPlanJson()).append("\n");
        sb.append("本周训练计划：").append(weekly.workoutPlanJson()).append("\n");
        sb.append("本周内容策略：").append(weekly.contentStrategy()).append("\n");
        sb.append("发布日期：").append(planDate).append("\n");
        if (StringUtils.hasText(category)) {
            sb.append("内容分类：").append(category).append("\n");
        }
        sb.append("\n").append(CONTENT_PROMPT);
        return sb.toString();
    }

    private AiParsedContent parseAiResponse(String raw) {
        String json = raw.trim();
        if (json.startsWith("```")) {
            int start = json.indexOf('\n');
            int end = json.lastIndexOf("```");
            json = (start > 0 && end > start) ? json.substring(start, end).trim() : json;
        }
        com.alibaba.fastjson2.JSONObject obj;
        try {
            obj = com.alibaba.fastjson2.JSONObject.parseObject(json);
        } catch (Exception e) {
            log.warn("ContentGeneration AI response parse failed, raw={}", raw);
            throw new ContentException("AI_RESPONSE_PARSE_FAILED",
                    "failed to parse AI response as JSON: " + e.getMessage());
        }
        String title = obj.getString("title");
        String body = obj.getString("body");
        List<String> topicTags = obj.getJSONArray("topicTags") == null ? List.of()
                : obj.getJSONArray("topicTags").toList(String.class);
        String coverCopy = obj.getString("coverCopy");
        List<String> imagePrompts = obj.getJSONArray("imagePrompts") == null ? List.of()
                : obj.getJSONArray("imagePrompts").toList(String.class);
        List<String> dishSteps = obj.getJSONArray("dishSteps") == null ? List.of()
                : obj.getJSONArray("dishSteps").toList(String.class);
        String nutritionSummary = obj.getString("nutritionSummary");
        String workoutContent = obj.getString("workoutContent");
        String videoScript = obj.getString("videoScript");
        String voiceScript = obj.getString("voiceScript");
        List<String> storyboard = obj.getJSONArray("storyboard") == null ? List.of()
                : obj.getJSONArray("storyboard").toList(String.class);
        String suggestedPublishTime = obj.getString("suggestedPublishTime");
        String riskWarnings = obj.getString("riskWarnings");

        List<String> warnings = new ArrayList<>();
        if ("无".equals(riskWarnings) || !StringUtils.hasText(riskWarnings)) {
            riskWarnings = "";
        } else {
            warnings.add("内容风险：" + riskWarnings);
        }

        return new AiParsedContent(
                StringUtils.hasText(title) ? title : "",
                StringUtils.hasText(body) ? body : "",
                topicTags,
                StringUtils.hasText(coverCopy) ? coverCopy : "",
                imagePrompts,
                dishSteps,
                StringUtils.hasText(nutritionSummary) ? nutritionSummary : "",
                StringUtils.hasText(workoutContent) ? workoutContent : "",
                StringUtils.hasText(videoScript) ? videoScript : "",
                StringUtils.hasText(voiceScript) ? voiceScript : "",
                storyboard,
                StringUtils.hasText(suggestedPublishTime) ? suggestedPublishTime : "",
                riskWarnings,
                warnings);
    }

    // 修复点：调用 NutritionService 重算营养数据
    private String recalculateNutrition(AiParsedContent parsed) {
        try {
            List<NutritionIngredient> ingredients = new ArrayList<>();
            for (String step : parsed.dishSteps()) {
                ingredients.add(new NutritionIngredient(step, BigDecimal.ONE, "份"));
            }
            if (ingredients.isEmpty()) {
                return "{}";
            }
            NutritionRequest request = new NutritionRequest(ingredients, 1);
            NutritionResult result = nutritionService.calculate(request);
            if (result != null && result.success() && result.calculationComplete()) {
                com.alibaba.fastjson2.JSONObject json = new com.alibaba.fastjson2.JSONObject();
                json.put("totalCalories", result.totalCalories());
                json.put("proteinGrams", result.proteinGrams());
                json.put("fatGrams", result.fatGrams());
                json.put("carbohydrateGrams", result.carbohydrateGrams());
                json.put("fiberGrams", result.fiberGrams());
                json.put("source", "AI_GENERATED_PLUS_RECALC");
                return json.toJSONString();
            }
        } catch (Exception e) {
            log.warn("ContentGeneration nutrition recalculation failed", e);
        }
        return "{}";
    }

    // 修复点：校验关键字段，缺失则标记失败
    private List<String> validateRequiredFields(AiParsedContent parsed) {
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(parsed.title())) missing.add("title");
        if (!StringUtils.hasText(parsed.body())) missing.add("body");
        if (parsed.topicTags().isEmpty()) missing.add("topicTags");
        if (!StringUtils.hasText(parsed.coverCopy())) missing.add("coverCopy");
        if (parsed.imagePrompts().isEmpty()) missing.add("imagePrompts");
        return missing;
    }

    public record AiParsedContent(
            String title, String body, List<String> topicTags,
            String coverCopy, List<String> imagePrompts,
            List<String> dishSteps, String nutritionSummary,
            String workoutContent, String videoScript, String voiceScript,
            List<String> storyboard, String suggestedPublishTime,
            String riskWarnings, List<String> warnings) {}

    public record GenerationResult(
            AiParsedContent content,
            String nutritionDataJson,
            boolean fieldsComplete,
            List<String> missingFields) {}
}
