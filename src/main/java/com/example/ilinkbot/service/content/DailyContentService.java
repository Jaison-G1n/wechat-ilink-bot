package com.example.ilinkbot.service.content;

import com.example.ilinkbot.db.model.content.DailyContentPlanRecord;
import com.example.ilinkbot.db.model.content.WeeklyPlanRecord;
import com.example.ilinkbot.db.repository.content.DailyContentPlanRepository;
import com.example.ilinkbot.db.repository.content.WeeklyPlanRepository;
import com.example.ilinkbot.exception.ContentException;
import com.example.ilinkbot.model.content.dto.DailyContentResult;
import com.example.ilinkbot.model.content.dto.GenerateContentRequest;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Slf4j
@Service
@RequiredArgsConstructor
public class DailyContentService {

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
              "voiceScript": "口播配音稿（100字以内，自然口语）",
              "riskWarnings": "内容风险提示，如涉及敏感词、夸大宣传等（无风险则填'无'）"
            }
            """;

    private final BotUserResolver userResolver;
    private final WeeklyPlanRepository weeklyPlanRepository;
    private final DailyContentPlanRepository dailyContentPlanRepository;
    @Qualifier("plainChatClient")
    private final ChatClient chatClient;

    @Transactional
    public DailyContentResult generateDailyContent(GenerateContentRequest request) {
        if (request == null || !StringUtils.hasText(request.ilinkUserId())
                || !StringUtils.hasText(request.planDate())
                || !StringUtils.hasText(request.uniqueKey())) {
            log.warn("generateDailyContent failed: missing required fields");
            return DailyContentResult.failure("INVALID_REQUEST",
                    "ilinkUserId/planDate/uniqueKey are required");
        }
        long userId = resolveUserId(request.ilinkUserId());
        log.info("generateDailyContent userId={} weeklyPlanId={} planDate={} uniqueKey={}",
                userId, request.weeklyPlanId(), request.planDate(), request.uniqueKey());

        var existing = dailyContentPlanRepository.findByUniqueKey(
                request.weeklyPlanId(), request.uniqueKey());
        if (existing.isPresent()) {
            DailyContentPlanRecord record = existing.get();
            log.info("generateDailyContent idempotent hit userId={} uniqueKey={} planId={}",
                    userId, request.uniqueKey(), record.id());
            return mapToResult(record, List.of());
        }

        String weekStart = java.time.LocalDate.parse(request.planDate())
                .with(java.time.DayOfWeek.MONDAY).format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE);
        WeeklyPlanRecord weekly = weeklyPlanRepository.findCurrentByUser(userId, weekStart)
                .orElseThrow(() -> new ContentException("WEEKLY_PLAN_NOT_FOUND",
                        "weekly plan not found for weekStart=" + weekStart));

        DailyContentPlanRecord daily = dailyContentPlanRepository.insert(
                request.weeklyPlanId(), request.planDate(), request.uniqueKey());

        AiContent aiContent = callAiContentGeneration(weekly, daily, request);
        updateDailyPlanContent(daily.id(), aiContent);

        DailyContentPlanRecord updated = dailyContentPlanRepository.findById(daily.id())
                .orElse(daily);
        log.info("generateDailyContent completed userId={} planId={}", userId, updated.id());
        return mapToResult(updated, aiContent.warnings());
    }

    private AiContent callAiContentGeneration(WeeklyPlanRecord weekly, DailyContentPlanRecord daily,
            GenerateContentRequest request) {
        String context = buildContext(weekly, daily, request);
        String raw;
        try {
            raw = chatClient.prompt().user(context).call().content();
        } catch (RuntimeException e) {
            log.error("generateDailyContent AI call failed weeklyPlanId={}", weekly.id(), e);
            throw new ContentException("AI_CALL_FAILED", "content generation AI call failed: " + e.getMessage());
        }
        if (!StringUtils.hasText(raw)) {
            throw new ContentException("AI_RESPONSE_EMPTY", "AI returned empty response");
        }
        return parseAiResponse(raw);
    }

    private String buildContext(WeeklyPlanRecord weekly, DailyContentPlanRecord daily,
            GenerateContentRequest request) {
        StringBuilder sb = new StringBuilder();
        sb.append("本周饮食计划：").append(weekly.dietPlanJson()).append("\n");
        sb.append("本周训练计划：").append(weekly.workoutPlanJson()).append("\n");
        sb.append("本周内容策略：").append(weekly.contentStrategy()).append("\n");
        sb.append("发布日期：").append(request.planDate()).append("\n");
        if (request.category() != null) {
            sb.append("内容分类：").append(request.category().getDescription()).append("\n");
        }
        sb.append("\n").append(CONTENT_PROMPT);
        return sb.toString();
    }

    private AiContent parseAiResponse(String raw) {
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
            log.warn("generateDailyContent AI response parse failed, raw={}", raw);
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
        String voiceScript = obj.getString("voiceScript");
        String riskWarnings = obj.getString("riskWarnings");

        List<String> warnings = new java.util.ArrayList<>();
        if ("无".equals(riskWarnings) || !StringUtils.hasText(riskWarnings)) {
            riskWarnings = "";
        } else {
            warnings.add("内容风险：" + riskWarnings);
        }
        return new AiContent(
                StringUtils.hasText(title) ? title : "",
                StringUtils.hasText(body) ? body : "",
                topicTags,
                StringUtils.hasText(coverCopy) ? coverCopy : "",
                imagePrompts,
                StringUtils.hasText(voiceScript) ? voiceScript : "",
                riskWarnings,
                warnings);
    }

    private void updateDailyPlanContent(long dailyId, AiContent ai) {
        dailyContentPlanRepository.updateContent(dailyId, ai.title(), ai.body(),
                com.alibaba.fastjson2.JSONArray.toJSONString(ai.topicTags()),
                ai.coverCopy(), com.alibaba.fastjson2.JSONArray.toJSONString(ai.imagePrompts()),
                "[]", "[]", "{}", "", ai.voiceScript(), "", "[]",
                ai.riskWarnings(), null, "GENERATED");
    }

    private DailyContentResult mapToResult(DailyContentPlanRecord record, List<String> warnings) {
        List<String> tags = parseJsonArray(record.topicTagsJson());
        List<String> prompts = parseJsonArray(record.imagePromptJson());
        List<String> urls = parseJsonArray(record.imageUrlsJson());
        return DailyContentResult.success(record.id(), record.weeklyPlanId(), record.planDate(),
                record.contentTitle(), record.contentBody(), tags, record.coverCopy(),
                prompts, urls, record.dishStepsJson(), record.nutritionDataJson(),
                record.workoutContent(), record.videoScript(), record.voiceScript(),
                record.riskWarnings(), record.suggestedPublishTime(), record.status(),
                record.createdAt().toString(), warnings);
    }

    private List<String> parseJsonArray(String json) {
        if (!StringUtils.hasText(json) || "[]".equals(json)) return List.of();
        try {
            return com.alibaba.fastjson2.JSON.parseArray(json, String.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    private long resolveUserId(String ilinkUserId) {
        try {
            return userResolver.requireDatabaseUserId(ilinkUserId);
        } catch (Exception e) {
            throw new ContentException("USER_CONTEXT_REQUIRED",
                    "user resolution failed: " + e.getMessage());
        }
    }

    private record AiContent(
            String title, String body, List<String> topicTags,
            String coverCopy, List<String> imagePrompts,
            String voiceScript, String riskWarnings, List<String> warnings) {}
}
