package com.example.ilinkbot.intent;

import com.example.ilinkbot.config.IntentModelProperties;
import com.example.ilinkbot.model.chat.ChatMessage;
import com.example.ilinkbot.model.chat.ChatRequest;
import com.example.ilinkbot.model.chat.ChatResponse;
import com.example.ilinkbot.model.chat.Choice;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
public class LargeLanguageModelIntentDetector implements SemanticTextIntentDetector {

    private static final String SYSTEM_PROMPT = """
            你是微信机器人的文本意图路由，只做分类，不回答用户问题。
            只输出一行JSON，不要Markdown，不要解释。
            JSON格式：
            {"intent":"CHAT|READ_TEXT|VOICE_REPLY|READ_LAST_REPLY|IMAGE_GENERATION|FILE_GENERATION|AUDIO_ANALYSIS_PENDING|RECIPE","text":"清理后的用户任务"}

            分类规则：
            1. READ_TEXT：用户要求朗读、念、读出一段明确的文字。text 只保留需要原样朗读的文字。
            2. VOICE_REPLY：用户要求机器人用语音或音频回答问题。text 保留需要回答的问题。
            3. READ_LAST_REPLY：用户要求把刚才或上一条回答转成语音。text 可以为空。
            4. IMAGE_GENERATION：用户明确要求生成、绘制或修改图片。text 保留画面和修改要求。
            5. FILE_GENERATION：用户明确要求生成、制作或导出可下载的 Word、Excel、PDF、TXT、Markdown 文件。text 保留完整文件要求。
            6. AUDIO_ANALYSIS_PENDING：用户要求收到下一段语音、唱歌或环境声后再分析。text 保留分析任务。
            7. CHAT：普通聊天、写作、解释概念；只要求写一段文字但未要求生成可下载文件，也属于 CHAT。

            8. RECIPE：用户想做饭、制定菜单、推荐菜谱、根据冰箱食材做菜、询问今晚吃什么、安排几个人吃饭等。text 填用户的菜谱需求，不要回答菜谱。
            注意：运动、训练、健身、减脂、增肌、跑步、游泳、骑行、热量消耗等请求不属于RECIPE。RECIPE 仅用于饮食菜谱。

            询问"能否生成文件、如何实现文件生成、Word是什么"属于CHAT，不要直接生成文件。
            """;
    private static final String HEALTH_ROUTING_RULES = """

            健康业务还允许以下分类：ACTIVITY_RECORD、HEALTH_PLANNING、DINNER_PLANNING、AGENT。
            ACTIVITY_RECORD：用户明确要求记录已经完成的运动。
            HEALTH_PLANNING：用户明确要求同时规划饮食和运动。
            DINNER_PLANNING：用户只要求完整晚餐或菜谱规划。
            WORKOUT_PLANNING：用户明确要求单独制定运动计划，或询问运动安排，不涉及饮食规划。
            AGENT\uFF1A\u5E93\u5B58\u67E5\u8BE2\u6216\u66F4\u65B0\u3001\u5355\u9879\u70ED\u91CF\u8BA1\u7B97\u3001\u5929\u6C14\u3001\u63D0\u9192\u7B49\u53EF\u7531\u666E\u901A\u5DE5\u5177\u72EC\u7ACB\u56DE\u7B54\u7684\u95EE\u9898\u3002
            记录意图优先于规划；仅出现"热量、吃饭、运动"等单个词不能判为HEALTH_PLANNING。
            """;

    private final WebClient.Builder webClientBuilder;
    private final IntentModelProperties properties;
    private final ObjectMapper objectMapper;

    @Override
    public SemanticTextIntent detect(String text) {
        if (!StringUtils.hasText(text)) return SemanticTextIntent.unknown();
        SemanticTextIntent localHealthIntent = detectLocalHealthIntent(text);
        if (localHealthIntent != null) return localHealthIntent;
        if (!StringUtils.hasText(properties.getApiKey())) {
            log.warn("语义意图识别跳过：大语言模型 API Key 未配置");
            return SemanticTextIntent.chat();
        }
        try {
            ChatResponse response = webClientBuilder.baseUrl(properties.getBaseUrl()).build().post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .bodyValue(buildRequest(text)).retrieve().bodyToMono(ChatResponse.class)
                    .timeout(properties.getTimeout()).onErrorResume(WebClientResponseException.class, this::handleHttpError).block();
            SemanticTextIntent intent = parseIntent(extractReply(response));
            log.info("流程=意图识别 步骤=语义分类完成 意图={} 输入字符数={}", intent.type(), text.length());
            return intent;
        } catch (RuntimeException e) {
            log.error("流程=意图识别 步骤=语义分类失败，按普通聊天处理", e);
            return SemanticTextIntent.chat();
        }
    }

    private SemanticTextIntent detectLocalHealthIntent(String text) {
        boolean activity = containsAny(text, "跑步", "跑了", "运动", "训练", "健身", "游泳", "骑行", "练什么");
        boolean meal = containsAny(text, "吃什么", "晚餐", "饮食", "菜谱", "冰箱", "菜谱");
        boolean planning = containsAny(text, "安排", "规划", "计划", "帮我");
        boolean explicitRecord = containsAny(text, "记录", "记下来", "保存这次运动")
                && containsAny(text, "跑了", "走了", "骑了", "游了", "练了", "完成了");
        if (explicitRecord && !(meal && planning)) {
            return new SemanticTextIntent(SemanticTextIntentType.ACTIVITY_RECORD, text.trim());
        }
        if (activity && planning && !meal) {
            return new SemanticTextIntent(SemanticTextIntentType.WORKOUT_PLANNING, text.trim());
        }
        if (meal && activity && planning) {
            return new SemanticTextIntent(SemanticTextIntentType.HEALTH_PLANNING, text.trim());
        }
        if (meal && planning) {
            return new SemanticTextIntent(SemanticTextIntentType.DINNER_PLANNING, text.trim());
        }
        return null;
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    private ChatRequest buildRequest(String text) {
        return new ChatRequest(properties.getModel(),
                List.of(new ChatMessage("system", SYSTEM_PROMPT + HEALTH_ROUTING_RULES), new ChatMessage("user", text)),
                properties.getTemperature(), properties.getMaxTokens());
    }

    private Mono<ChatResponse> handleHttpError(WebClientResponseException error) {
        log.error("语义意图识别 HTTP 调用失败 status={}", error.getStatusCode());
        return Mono.empty();
    }

    private String extractReply(ChatResponse response) {
        if (response == null || response.getChoices() == null || response.getChoices().isEmpty()) return "";
        Choice choice = response.getChoices().getFirst();
        return choice == null || choice.getMessage() == null ? "" : choice.getMessage().getContent();
    }

    SemanticTextIntent parseIntent(String content) {
        if (!StringUtils.hasText(content)) return SemanticTextIntent.chat();
        try {
            JsonNode root = objectMapper.readTree(stripCodeFence(content.trim()));
            return new SemanticTextIntent(parseType(root.path("intent").asText("")), root.path("text").asText("").trim());
        } catch (RuntimeException | java.io.IOException e) {
            log.warn("语义意图识别 JSON 解析失败 contentLength={}", content.length());
            return SemanticTextIntent.chat();
        }
    }

    private SemanticTextIntentType parseType(String rawType) {
        if (!StringUtils.hasText(rawType)) return SemanticTextIntentType.CHAT;
        try { return SemanticTextIntentType.valueOf(rawType.trim().toUpperCase()); }
        catch (IllegalArgumentException e) { return SemanticTextIntentType.CHAT; }
    }

    private String stripCodeFence(String content) {
        String result = content;
        if (result.startsWith("```")) result = result.replaceFirst("^```(?:json)?", "").trim();
        if (result.endsWith("```")) result = result.substring(0, result.length() - 3).trim();
        return result;
    }
}
