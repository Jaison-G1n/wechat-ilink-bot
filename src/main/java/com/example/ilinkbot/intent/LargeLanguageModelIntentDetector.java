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
            你是微信机器人的文本意图路由器，只做分类，不回答用户问题。
            请只输出一行 JSON，不要 Markdown，不要解释。

            JSON 格式：
            {"intent":"CHAT|READ_TEXT|VOICE_REPLY|READ_LAST_REPLY|IMAGE_GENERATION|AUDIO_ANALYSIS_PENDING|RECIPE","text":"清理后的用户任务"}

            分类规则：
            1. READ_TEXT：用户要求朗读、念、读出某段明确文字。text 填要原样朗读的文字，不要扩写。
            2. VOICE_REPLY：用户明确要求机器人用语音、音频、声音回答当前问题。text 填要回答的问题。
            3. READ_LAST_REPLY：用户要求把刚才/上一条回答读出来、转成语音。text 可为空。
            4. IMAGE_GENERATION：用户想生成、画、出图、做一张图片/照片，或基于上一张生成图做尺寸/内容修改。text 填生图提示词或修改要求。
            5. AUDIO_ANALYSIS_PENDING：用户要求下一段语音、唱歌、环境声、语气等之后再分析。text 填分析任务。
            6. CHAT：普通聊天、写作、解释概念、询问“语音识别是什么/SILK是什么/怎么实现语音”等。
            7. RECIPE：用户想做饭、制定菜单、推荐菜谱、根据冰箱食材做菜、询问今晚吃什么、安排几个人吃饭等。text 填用户的菜谱需求，不要回答菜谱。
            
            
            不要把“解释语音、TTS、SILK、图片生成原理”的问题分类成 VOICE_REPLY 或 IMAGE_GENERATION。
            """;

    private final WebClient.Builder webClientBuilder;

    private final IntentModelProperties properties;

    private final ObjectMapper objectMapper;

    @Override
    public SemanticTextIntent detect(String text) {
        if (!StringUtils.hasText(text)) {
            return SemanticTextIntent.unknown();
        }
        if (!StringUtils.hasText(properties.getApiKey())) {
            log.warn("语义意图识别跳过：大语言模型 API Key 未配置");
            return SemanticTextIntent.chat();
        }

        try {
            ChatResponse response = webClientBuilder
                    .baseUrl(properties.getBaseUrl())
                .build()
                .post()
                .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(buildRequest(text))
                    .retrieve()
                    .bodyToMono(ChatResponse.class)
                    .timeout(properties.getTimeout())
                    .onErrorResume(WebClientResponseException.class, this::handleHttpError)
                    .block();

            SemanticTextIntent intent = parseIntent(extractReply(response));
            log.info("语义意图识别完成 intent={} textLength={}", intent.type(), text.length());
            return intent;
        } catch (RuntimeException e) {
            log.error("语义意图识别失败，按普通聊天处理", e);
            return SemanticTextIntent.chat();
        }
    }

    private ChatRequest buildRequest(String text) {
        return new ChatRequest(
                properties.getModel(),
                List.of(
                    new ChatMessage("system", SYSTEM_PROMPT),
                    new ChatMessage("user", text)
                ),
                properties.getTemperature(),
                properties.getMaxTokens()
        );
    }

    private Mono<ChatResponse> handleHttpError(WebClientResponseException e) {
        log.error("语义意图识别 HTTP 调用失败 status={}", e.getStatusCode(), e);
        return Mono.empty();
    }

    private String extractReply(ChatResponse response) {
        if (response == null || response.getChoices() == null || response.getChoices().isEmpty()) {
            return "";
        }

        Choice firstChoice = response.getChoices().getFirst();
        if (firstChoice == null || firstChoice.getMessage() == null) {
            return "";
        }

        return firstChoice.getMessage().getContent();
    }

    SemanticTextIntent parseIntent(String content) {
        if (!StringUtils.hasText(content)) {
            return SemanticTextIntent.chat();
        }
        try {
            String json = stripCodeFence(content.trim());
            JsonNode root = objectMapper.readTree(json);
            SemanticTextIntentType type = parseType(root.path("intent").asText(""));
            String intentText = root.path("text").asText("").trim();
            return new SemanticTextIntent(type, intentText);
        } catch (RuntimeException | java.io.IOException e) {
            log.warn("语义意图识别 JSON 解析失败 contentLength={}", content.length());
            return SemanticTextIntent.chat();
        }
    }

    private SemanticTextIntentType parseType(String rawType) {
        if (!StringUtils.hasText(rawType)) {
            return SemanticTextIntentType.CHAT;
        }
        try {
            return SemanticTextIntentType.valueOf(rawType.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return SemanticTextIntentType.CHAT;
        }
    }

    private String stripCodeFence(String content) {
        String result = content;
        if (result.startsWith("```")) {
            result = result.replaceFirst("^```(?:json)?", "").trim();
        }
        if (result.endsWith("```")) {
            result = result.substring(0, result.length() - 3).trim();
        }
        return result;
    }
}
