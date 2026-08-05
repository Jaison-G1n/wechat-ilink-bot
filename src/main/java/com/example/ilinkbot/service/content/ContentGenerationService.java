package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.knowledge.KnowledgeCitation;
import com.example.ilinkbot.knowledge.KnowledgeContext;
import com.example.ilinkbot.knowledge.KnowledgePackage;
import com.example.ilinkbot.knowledge.KnowledgeQuery;
import com.example.ilinkbot.knowledge.KnowledgeRetriever;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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
                "配图的AI绘画提示词（英文，描述画面构图、光线、风格）"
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
    private final KnowledgeRetriever knowledgeRetriever;

    public GenerationResult generateFullContent(WeeklyPlanRecord weekly, DailyContentPlanRecord daily,
            String planDate, String category) {
        DailyMenuContext dailyMenu = resolveDailyMenu(weekly, planDate);
        String context = buildContext(weekly, dailyMenu, category);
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
        boolean singleNote = isSingleNotePlan(weekly);
        AiParsedContent parsed = parseAiResponse(raw);
        if (singleNote) {
            parsed = removeSingleNoteDayMarkers(parsed);
        } else {
            parsed = addRequiredDayMarker(parsed, dailyMenu);
        }

        // 周计划发布链路只负责菜单、文案和配图；营养工具属于独立的健康问答流程。
        // 通过 contentStrategy.source 区分，避免生成小红书笔记时隐式调用 NutritionService。
        String nutritionDataJson = isWeeklyPublishingPlan(weekly) || singleNote
                ? "{}"
                : recalculateNutrition(parsed);

        // 修复点：校验关键字段是否缺失
        List<String> missingFields = validateRequiredFields(parsed);
        boolean fieldsComplete = missingFields.isEmpty();

        return new GenerationResult(parsed, nutritionDataJson, fieldsComplete, missingFields);
    }

    /**
     * Selects the only menu that the current post is allowed to describe. The old
     * implementation gave the model all seven days, which let it reuse a menu from
     * another date when drafting a post.
     */
    private DailyMenuContext resolveDailyMenu(WeeklyPlanRecord weekly, String planDate) {
        try {
            LocalDate weekStart = LocalDate.parse(weekly.planWeekStart());
            LocalDate date = LocalDate.parse(planDate);
            long offset = ChronoUnit.DAYS.between(weekStart, date);
            if (offset < 0 || offset > 6) {
                throw new ContentException("PLAN_DATE_OUT_OF_RANGE",
                        "planDate must be within the weekly plan: " + planDate);
            }

            com.alibaba.fastjson2.JSONObject root = com.alibaba.fastjson2.JSON.parseObject(weekly.dietPlanJson());
            com.alibaba.fastjson2.JSONArray days = root == null ? null : root.getJSONArray("days");
            if (days == null) {
                // SingleNotePublishingService creates a temporary one-day plan whose
                // only content source is testTopic. Keep that test workflow compatible
                // without weakening validation for ordinary weekly plans.
                String testTopic = root == null ? null : root.getString("testTopic");
                if (StringUtils.hasText(testTopic) && offset == 0) {
                    com.alibaba.fastjson2.JSONObject menu = new com.alibaba.fastjson2.JSONObject();
                    com.alibaba.fastjson2.JSONArray dishes = new com.alibaba.fastjson2.JSONArray();
                    com.alibaba.fastjson2.JSONObject dish = new com.alibaba.fastjson2.JSONObject();
                    dish.put("name", testTopic.trim());
                    dish.put("type", "测试主题");
                    dish.put("ingredients", new com.alibaba.fastjson2.JSONArray());
                    dishes.add(dish);
                    menu.put("date", planDate);
                    menu.put("menu", dishes);
                    return new DailyMenuContext(date, 1, menu.toJSONString());
                }
                throw new ContentException("DAILY_MENU_NOT_FOUND", "weekly diet plan has no days");
            }
            for (int index = 0; index < days.size(); index++) {
                com.alibaba.fastjson2.JSONObject item = days.getJSONObject(index);
                if (item != null && planDate.equals(item.getString("date"))) {
                    return new DailyMenuContext(date, Math.toIntExact(offset + 1), item.toJSONString());
                }
            }
            throw new ContentException("DAILY_MENU_NOT_FOUND", "no menu found for planDate=" + planDate);
        } catch (ContentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new ContentException("WEEKLY_PLAN_DATA_INVALID",
                    "cannot resolve daily menu: " + exception.getMessage());
        }
    }

    private String buildContext(WeeklyPlanRecord weekly, DailyMenuContext dailyMenu, String category) {
        if (isSingleNotePlan(weekly)) {
            return buildSingleNoteContext(weekly, category);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("当前笔记日期：").append(dailyMenu.planDate()).append("\n");
        sb.append("当前是本周第 ").append(dailyMenu.dayNumber()).append(" 天（Day ")
                .append(dailyMenu.dayNumber()).append("）。\n");
        sb.append("当天唯一允许使用的菜单：").append(dailyMenu.menuJson()).append("\n");
        sb.append("本周训练计划：").append(weekly.workoutPlanJson()).append("\n");
        sb.append("本周内容策略：").append(weekly.contentStrategy()).append("\n");
        if (StringUtils.hasText(category)) {
            sb.append("内容分类：").append(category).append("\n");
        }
        sb.append("硬性要求：正文第一行必须是“Day ").append(dailyMenu.dayNumber())
                .append(" | ").append(dailyMenu.planDate()).append("”；标题、正文、做法和配图提示词"
                        + "只能描述上述当天菜单，不得引用其他日期的菜品，也不得自行编造或替换菜品。\n");
        appendKnowledgeRules(sb, dailyMenu.menuJson());
        sb.append("\n").append(CONTENT_PROMPT);
        return sb.toString();
    }

    /** 为单篇测试笔记提供独立提示词，避免继承周计划的日期和 Day 标记。 */
    private String buildSingleNoteContext(WeeklyPlanRecord weekly, String category) {
        StringBuilder sb = new StringBuilder();
        sb.append("This is an independent Xiaohongshu single-note test.\n")
                .append("Creative topic: ").append(singleNoteTopic(weekly)).append("\n")
                .append("Create one complete post freely around this topic.\n")
                .append("Do not output Day 1, any day number, 第1天, any date, weekly-plan labels, or menu-day markers.\n")
                .append("Use natural Chinese suitable for Xiaohongshu.\n");
        if (StringUtils.hasText(category)) {
            sb.append("Content category: ").append(category).append("\n");
        }
        appendKnowledgeRules(sb, null);
        sb.append("Return only the JSON fields required by the content-generation schema.\n")
                .append(CONTENT_PROMPT)
                .append("\nFinal single-note rule: ignore weekly dates and menus; write only around the creative topic, with no Day labels or date prefixes.\n");
        return sb.toString();
    }

    /** 按场景检索规则文档并拼成"创作规范"段；检索异常或为空时静默降级，不阻断生成。 */
    private void appendKnowledgeRules(StringBuilder sb, String menuJson) {
        try {
            List<KnowledgeCitation> citations = new ArrayList<>();
            citations.addAll(retrieveKnowledge(KnowledgePackage.BRAND_VOICE,
                    "小红书 文案 语气 风格 品牌 合规"));
            citations.addAll(retrieveKnowledge(KnowledgePackage.XIAOHONGSHU_CONTENT,
                    "标题 正文 封面 话题 结构 小红书"));
            citations.addAll(retrieveKnowledge(KnowledgePackage.HEALTH_SAFETY,
                    "健康 安全 边界 夸大 参考估算 医疗"));
            if (StringUtils.hasText(menuJson) && menuJson.contains("ingredients")) {
                citations.addAll(retrieveKnowledge(KnowledgePackage.RECIPE_INGREDIENT,
                        "食材 规则 份量 替换 库存"));
            }
            if (citations.isEmpty()) {
                return;
            }
            sb.append("\n【创作规范（必须遵守）】\n");
            for (KnowledgeCitation citation : citations) {
                sb.append("- ").append(citation.title()).append("：").append(citation.snippet()).append("\n");
            }
            log.info("ContentGeneration knowledge rules injected count={}", citations.size());
        } catch (RuntimeException exception) {
            log.warn("ContentGeneration knowledge retrieval failed, degrade without rules", exception);
        }
    }

    private List<KnowledgeCitation> retrieveKnowledge(KnowledgePackage knowledgePackage, String keywords) {
        KnowledgeContext context = knowledgeRetriever.retrieve(
                new KnowledgeQuery(knowledgePackage, keywords, List.of(), 5, 2500));
        return context == null ? List.of() : context.citations();
    }

    /** Ensures every persisted post can be identified as the exact day in the weekly plan. */
    private AiParsedContent addRequiredDayMarker(AiParsedContent parsed, DailyMenuContext dailyMenu) {
        String marker = "Day " + dailyMenu.dayNumber() + " | " + dailyMenu.planDate();
        String body = parsed.body();
        if (!body.startsWith(marker)) {
            body = marker + "\n" + body;
        }
        return new AiParsedContent(parsed.title(), body, parsed.topicTags(), parsed.coverCopy(),
                parsed.imagePrompts(), parsed.dishSteps(), parsed.nutritionSummary(),
                parsed.workoutContent(), parsed.videoScript(), parsed.voiceScript(),
                parsed.storyboard(), parsed.suggestedPublishTime(), parsed.riskWarnings(), parsed.warnings());
    }

    /** 单篇测试笔记不能继承周计划的 Day 1/日期前缀。 */
    private AiParsedContent removeSingleNoteDayMarkers(AiParsedContent parsed) {
        String title = stripSingleNoteDayPrefix(parsed.title());
        String body = stripSingleNoteBodyDayLine(parsed.body());
        return new AiParsedContent(title, body, parsed.topicTags(), parsed.coverCopy(),
                parsed.imagePrompts(), parsed.dishSteps(), parsed.nutritionSummary(),
                parsed.workoutContent(), parsed.videoScript(), parsed.voiceScript(),
                parsed.storyboard(), parsed.suggestedPublishTime(), parsed.riskWarnings(), parsed.warnings());
    }

    private String stripSingleNoteDayPrefix(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceFirst(
                "(?is)^\\s*(?:day\\s*\\d+\\s*(?:\\|[^\\r\\n]*|[-:：]\\s*)?|第\\s*[0-9一二三四五六七]+\\s*天\\s*[-:：|]?\\s*)",
                "").trim();
    }

    private String stripSingleNoteBodyDayLine(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceFirst(
                "(?is)^\\s*(?:day\\s*\\d+|第\\s*[0-9一二三四五六七]+\\s*天)[^\\r\\n]*(?:\\r?\\n|$)",
                "").trim();
    }

    /** 单篇测试计划由 SingleNotePublishingService 写入 testTopic 字段，用它区分周计划。 */
    private boolean isSingleNotePlan(WeeklyPlanRecord weekly) {
        return StringUtils.hasText(singleNoteTopic(weekly));
    }

    private String singleNoteTopic(WeeklyPlanRecord weekly) {
        if (weekly == null || !StringUtils.hasText(weekly.dietPlanJson())) {
            return "";
        }
        try {
            com.alibaba.fastjson2.JSONObject root =
                    com.alibaba.fastjson2.JSON.parseObject(weekly.dietPlanJson());
            return root == null ? "" : root.getString("testTopic");
        } catch (Exception exception) {
            return "";
        }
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

    /** 判断当前周计划是否来自小红书七日发布链路。 */
    private boolean isWeeklyPublishingPlan(WeeklyPlanRecord weekly) {
        if (weekly == null || !StringUtils.hasText(weekly.contentStrategy())) {
            return false;
        }
        try {
            com.alibaba.fastjson2.JSONObject strategy =
                    com.alibaba.fastjson2.JSON.parseObject(weekly.contentStrategy());
            return strategy != null && "weekly_health_workflow".equals(strategy.getString("source"));
        } catch (Exception exception) {
            log.debug("读取周计划内容策略失败，继续使用默认营养流程 planId={}", weekly.id());
            return false;
        }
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

    private record DailyMenuContext(LocalDate planDate, int dayNumber, String menuJson) {}
}
