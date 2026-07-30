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
              "ingredients": [
                {"name": "食材名称", "quantity": 200, "unit": "g"},
                {"name": "食材名称", "quantity": 100, "unit": "g"}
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
            注意：ingredients字段必须是一个数组，每个元素包含name（食材名称）、quantity（数量数字）、unit（单位），禁止把做菜步骤混入ingredients字段。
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

        String ingredientsJson = buildIngredientsJson(parsed);

        String nutritionDataJson = recalculateNutrition(parsed, ingredientsJson);

        List<String> missingFields = validateAllFields(parsed, nutritionDataJson);
        boolean fieldsComplete = missingFields.isEmpty();

        return new GenerationResult(parsed, ingredientsJson, nutritionDataJson, fieldsComplete, missingFields);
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

        List<IngredientItem> ingredients = parseIngredients(obj.getJSONArray("ingredients"));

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
                ingredients,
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

    private List<IngredientItem> parseIngredients(com.alibaba.fastjson2.JSONArray arr) {
        List<IngredientItem> result = new ArrayList<>();
        if (arr == null) return result;
        for (int i = 0; i < arr.size(); i++) {
            com.alibaba.fastjson2.JSONObject item = arr.getJSONObject(i);
            if (item == null) continue;
            String name = item.getString("name");
            if (!StringUtils.hasText(name)) continue;
            BigDecimal quantity = item.getBigDecimal("quantity");
            if (quantity == null) continue;
            String unit = item.getString("unit");
            if (!StringUtils.hasText(unit)) continue;
            result.add(new IngredientItem(name.trim(), quantity, unit.trim()));
        }
        return result;
    }

    private String buildIngredientsJson(AiParsedContent parsed) {
        if (parsed.ingredients().isEmpty()) return "[]";
        return com.alibaba.fastjson2.JSONArray.from(parsed.ingredients().stream()
                .map(i -> {
                    com.alibaba.fastjson2.JSONObject obj = new com.alibaba.fastjson2.JSONObject();
                    obj.put("name", i.name());
                    obj.put("quantity", i.quantity());
                    obj.put("unit", i.unit());
                    return obj;
                }).toList()).toJSONString();
    }

    private String recalculateNutrition(AiParsedContent parsed, String ingredientsJson) {
        try {
            if (parsed.ingredients().isEmpty()) return "{}";
            List<NutritionIngredient> nutritionIngredients = parsed.ingredients().stream()
                    .map(i -> new NutritionIngredient(i.name(), i.quantity(), i.unit()))
                    .toList();
            NutritionRequest request = new NutritionRequest(nutritionIngredients, 1);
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

    private List<String> validateAllFields(AiParsedContent parsed, String nutritionDataJson) {
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(parsed.title())) missing.add("title");
        if (!StringUtils.hasText(parsed.body())) missing.add("body");
        if (parsed.topicTags().isEmpty()) missing.add("topicTags");
        if (!StringUtils.hasText(parsed.coverCopy())) missing.add("coverCopy");
        if (parsed.imagePrompts().isEmpty()) missing.add("imagePrompts");
        if (parsed.ingredients().isEmpty()) missing.add("ingredients");
        if (parsed.dishSteps().isEmpty()) missing.add("dishSteps");
        if (!StringUtils.hasText(parsed.nutritionSummary())) missing.add("nutritionSummary");
        if (!StringUtils.hasText(parsed.workoutContent())) missing.add("workoutContent");
        if (!StringUtils.hasText(parsed.videoScript())) missing.add("videoScript");
        if (!StringUtils.hasText(parsed.voiceScript())) missing.add("voiceScript");
        if (parsed.storyboard().isEmpty()) missing.add("storyboard");
        if (!StringUtils.hasText(parsed.suggestedPublishTime())) missing.add("suggestedPublishTime");
        if (!StringUtils.hasText(nutritionDataJson) || "{}".equals(nutritionDataJson)) missing.add("nutritionData");
        return missing;
    }

    public record IngredientItem(String name, BigDecimal quantity, String unit) {}

    public record AiParsedContent(
            String title, String body, List<String> topicTags,
            String coverCopy, List<String> imagePrompts,
            List<IngredientItem> ingredients,
            List<String> dishSteps, String nutritionSummary,
            String workoutContent, String videoScript, String voiceScript,
            List<String> storyboard, String suggestedPublishTime,
            String riskWarnings, List<String> warnings) {}

    public record GenerationResult(
            AiParsedContent content,
            String ingredientsJson,
            String nutritionDataJson,
            boolean fieldsComplete,
            List<String> missingFields) {}
}
