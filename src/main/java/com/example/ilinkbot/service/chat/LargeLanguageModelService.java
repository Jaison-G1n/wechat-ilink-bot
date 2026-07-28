package com.example.ilinkbot.service.chat;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.example.ilinkbot.model.chat.ChatMessage;
import com.example.ilinkbot.model.chat.ChatRequest;
import com.example.ilinkbot.model.chat.ChatResponse;
import com.example.ilinkbot.model.chat.Choice;
import jakarta.annotation.PostConstruct;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

@Slf4j
@Service
public class LargeLanguageModelService implements ChatService {

    static final String FALLBACK_REPLY = "AI\u670d\u52a1\u6682\u65f6\u4e0d\u53ef\u7528\uff0c\u8bf7\u7a0d\u540e\u518d\u8bd5\u3002";

    private final WebClient.Builder webClientBuilder;
    private final LargeLanguageModelProperties properties;
    private final VoiceReplyProperties voiceReplyProperties;
    private final ChatClient chatClient;

    @Autowired
    public LargeLanguageModelService(
            WebClient.Builder webClientBuilder,
            LargeLanguageModelProperties properties,
            VoiceReplyProperties voiceReplyProperties,
            @Qualifier("plainChatClient") ChatClient chatClient
    ) {
        this.webClientBuilder = webClientBuilder;
        this.properties = properties;
        this.voiceReplyProperties = voiceReplyProperties;
        this.chatClient = chatClient;
    }

    /** 测试及兼容旧调用使用；未提供 ChatClient 时沿用原有 HTTP 调用。 */
    public LargeLanguageModelService(
            WebClient.Builder webClientBuilder,
            LargeLanguageModelProperties properties,
            VoiceReplyProperties voiceReplyProperties
    ) {
        this(webClientBuilder, properties, voiceReplyProperties, null);
    }

    @PostConstruct
    void logVoiceReplyModelConfiguration() {
        VoiceReplyProperties.Llm voiceLlm = voiceReplyProperties.getLlm();
        String configurationError = voiceLlm.validateForVoiceReply();
        if (StringUtils.hasText(configurationError)) {
            log.warn("Voice reply text model configuration is invalid error={}", configurationError);
            return;
        }
        log.info(
                "Voice reply text model configured model={} enableThinking={} timeoutSeconds={} maxOutputTokens={}",
                voiceLlm.getModel(),
                voiceLlm.isEnableThinking(),
                voiceLlm.getTimeoutSeconds(),
                voiceLlm.getMaxOutputTokens()
        );
    }

    @Override
    public String chat(String message) {
        if (chatClient != null) {
            return chatWithSpringAi(message);
        }
        return chatWithSystemPrompt(
                message,
                properties.getModel(),
                properties.getSystemPrompt(),
                properties.getTimeout(),
                null,
                null,
                false
        );
    }

    /** 由 Spring AI 完成普通对话及天气工具的自动调用循环。 */
    private String chatWithSpringAi(String message) {
        if (!StringUtils.hasText(properties.getApiKey())) {
            log.error("普通聊天模型 API Key 未配置");
            return FALLBACK_REPLY;
        }
        long startedAt = System.nanoTime();
        try {
            log.info("流程=普通聊天 步骤=请求Spring AI 模型={}", properties.getModel());
            String reply = chatClient.prompt().user(message).call().content();
            if (!StringUtils.hasText(reply)) {
                log.error("流程=普通聊天 步骤=Spring AI返回空内容 模型={}", properties.getModel());
                return FALLBACK_REPLY;
            }
            log.info("流程=普通聊天 步骤=Spring AI回复完成 模型={} 输出字符数={} 耗时={}ms",
                    properties.getModel(), codePointLength(reply), elapsedMillis(startedAt));
            return reply;
        } catch (RuntimeException e) {
            log.error("流程=普通聊天 步骤=Spring AI调用失败 模型={}", properties.getModel(), e);
            return FALLBACK_REPLY;
        }
    }

    @Override
    public String voiceChat(String message) {
        VoiceReplyProperties.Llm voiceLlm = voiceReplyProperties.getLlm();
        String configurationError = voiceLlm.validateForVoiceReply();
        if (StringUtils.hasText(configurationError)) {
            log.warn("Voice reply text model configuration is invalid error={}", configurationError);
            throw new LargeLanguageModelException("LLM_INVALID_REQUEST", configurationError);
        }

        return chatWithSystemPrompt(
                message,
                voiceLlm.getModel(),
                voiceLlm.resolvedSystemPrompt(),
                voiceLlm.timeout(),
                voiceLlm.getMaxOutputTokens(),
                voiceLlm.isEnableThinking(),
                true
        );
    }

    /** 使用普通聊天模型和独立系统提示词生成文件计划，不触发 Spring AI 工具调用。 */
    @Override
    public String planFile(String message, String systemPrompt) {
        if (!StringUtils.hasText(properties.getApiKey())) {
            throw new LargeLanguageModelException("FILE_PLAN_AUTH_ERROR", "文件规划模型 API Key 未配置");
        }
        String model = properties.getModel();
        long startedAt = System.nanoTime();
        try {
            log.info("流程=文件生成 步骤=请求文件规划模型 模型={} 输入字符数={}", model, codePointLength(message));
            ChatResponse response = webClientBuilder.baseUrl(properties.getBaseUrl()).build().post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(buildRequest(model, message, systemPrompt, null, null))
                    .retrieve()
                    .bodyToMono(ChatResponse.class)
                    .timeout(properties.getTimeout())
                    .retryWhen(Retry.backoff(2, Duration.ofMillis(300))
                            .maxBackoff(Duration.ofSeconds(2))
                            .filter(this::isRetryableFilePlanningError)
                            .doBeforeRetry(signal -> log.warn(
                                    "流程=文件生成 步骤=重试文件规划模型 模型={} 第{}次重试 原因={}",
                                    model, signal.totalRetries() + 1, signal.failure().getClass().getSimpleName())))
                    .block();
            String reply = extractReply(response);
            if (!StringUtils.hasText(reply)) {
                throw new LargeLanguageModelException("FILE_PLAN_EMPTY_RESPONSE", "文件规划模型返回空内容");
            }
            log.info("流程=文件生成 步骤=文件规划模型响应完成 模型={} 输出字符数={} 耗时={}ms",
                    model, codePointLength(reply), elapsedMillis(startedAt));
            return reply;
        } catch (LargeLanguageModelException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("流程=文件生成 步骤=文件规划模型调用失败 模型={} 耗时={}ms",
                    model, elapsedMillis(startedAt), e);
            throw new LargeLanguageModelException("FILE_PLAN_PROVIDER_ERROR", "文件规划模型连接失败，请稍后重试", e);
        }
    }

    /** 判断文件规划请求失败后是否值得自动重试。 */
    private boolean isRetryableFilePlanningError(Throwable error) {
        if (error instanceof WebClientRequestException || hasCause(error, TimeoutException.class)) {
            return true;
        }
        if (error instanceof WebClientResponseException responseError) {
            int status = responseError.getStatusCode().value();
            return status == 429 || status >= 500;
        }
        return false;
    }

    private String chatWithSystemPrompt(
            String message,
            String model,
            String systemPrompt,
            Duration timeout,
            Integer maxTokens,
            Boolean enableThinking,
            boolean voiceReply
    ) {
        if (!StringUtils.hasText(properties.getApiKey())) {
            if (voiceReply) {
                throw new LargeLanguageModelException("LLM_AUTH_ERROR", "LLM API key is not configured");
            }
            log.error("Chat model API key is not configured");
            return FALLBACK_REPLY;
        }

        long startedAt = System.nanoTime();
        try {
            logRequest(voiceReply, model, enableThinking, timeout, maxTokens, message);
            ChatResponse response = complete(buildRequest(model, message, systemPrompt, maxTokens, enableThinking), timeout, voiceReply);
            String reply = extractReply(response);
            if (!StringUtils.hasText(reply)) {
                log.error("LLM response was empty model={} modelRole={}", model, modelRole(voiceReply));
                if (voiceReply) {
                    throw new LargeLanguageModelException("LLM_EMPTY_RESPONSE", "LLM returned empty response");
                }
                return FALLBACK_REPLY;
            }

            logResponse(voiceReply, model, response, reply, startedAt);
            return reply;
        } catch (RuntimeException e) {
            if (voiceReply) {
                throw mapVoiceFailure(e, timeout, model, elapsedMillis(startedAt));
            }
            log.error("Chat model request failed model={}", model, e);
            return FALLBACK_REPLY;
        }
    }

    private ChatResponse complete(ChatRequest request, Duration timeout, boolean voiceReply) {
        if (!StringUtils.hasText(properties.getApiKey())) {
            if (voiceReply) {
                throw new LargeLanguageModelException("LLM_AUTH_ERROR", "LLM API key is not configured");
            }
            log.error("Chat model API key is not configured");
            return null;
        }

        Mono<ChatResponse> responseMono = webClientBuilder
                .baseUrl(properties.getBaseUrl())
                .build()
                .post()
                .uri("/chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .bodyValue(request)
                .retrieve()
                .bodyToMono(ChatResponse.class)
                .timeout(timeout);

        if (!voiceReply) {
            responseMono = responseMono.onErrorResume(WebClientResponseException.class, this::handleHttpError);
        }

        return responseMono.block();
    }

    private void logRequest(
            boolean voiceReply,
            String model,
            Boolean enableThinking,
            Duration timeout,
            Integer maxTokens,
            String message
    ) {
        if (voiceReply) {
            log.info(
                    "Voice reply text model request modelRole=VOICE_REPLY_TEXT model={} enableThinking={} timeoutSeconds={} maxOutputTokens={} inputCodePointLength={}",
                    model,
                    enableThinking,
                    timeout.toSeconds(),
                    maxTokens,
                    codePointLength(message)
            );
            return;
        }
        log.info("Chat model request model={} inputCodePointLength={}", model, codePointLength(message));
    }

    private void logResponse(boolean voiceReply, String model, ChatResponse response, String reply, long startedAt) {
        if (voiceReply) {
            String requestId = response != null && StringUtils.hasText(response.getId()) ? response.getId() : "unknown";
            log.info(
                    "Voice reply text model response modelRole=VOICE_REPLY_TEXT model={} elapsedMs={} outputCodePointLength={} requestId={}",
                    model,
                    elapsedMillis(startedAt),
                    codePointLength(reply),
                    requestId
            );
            return;
        }
        log.info("Chat model response model={} outputCodePointLength={}", model, codePointLength(reply));
    }

    private ChatRequest buildRequest(
            String model,
            String message,
            String systemPrompt,
            Integer maxTokens,
            Boolean enableThinking
    ) {
        return new ChatRequest(
                model,
                List.of(
                        new ChatMessage("system", systemPrompt),
                        new ChatMessage("user", message)
                ),
                properties.getTemperature(),
                normalizeMaxTokens(maxTokens),
                enableThinking
        );
    }

    private Integer normalizeMaxTokens(Integer maxTokens) {
        return maxTokens == null || maxTokens <= 0 ? null : maxTokens;
    }

    private Mono<ChatResponse> handleHttpError(WebClientResponseException exception) {
        log.error("Chat model HTTP request failed status={}", exception.getStatusCode());
        return Mono.empty();
    }

    private LargeLanguageModelException mapVoiceFailure(
            RuntimeException exception,
            Duration timeout,
            String model,
            long elapsedMillis
    ) {
        if (exception instanceof LargeLanguageModelException llmException) {
            return llmException;
        }
        if (hasCause(exception, TimeoutException.class)) {
            return logVoiceFailure("LLM_TIMEOUT", null, model, elapsedMillis, exception);
        }
        if (exception instanceof WebClientResponseException responseException) {
            return logVoiceFailure(
                    mapHttpFailureCode(responseException.getStatusCode().value()),
                    responseException.getStatusCode().value(),
                    model,
                    elapsedMillis,
                    exception
            );
        }
        if (exception instanceof WebClientRequestException) {
            return logVoiceFailure("LLM_PROVIDER_ERROR", null, model, elapsedMillis, exception);
        }
        return logVoiceFailure("LLM_PROVIDER_ERROR", null, model, elapsedMillis, exception);
    }

    private LargeLanguageModelException logVoiceFailure(
            String failureCode,
            Integer httpStatus,
            String model,
            long elapsedMillis,
            RuntimeException exception
    ) {
        log.warn(
                "Voice reply text model failed modelRole=VOICE_REPLY_TEXT model={} failureCode={} httpStatus={} elapsedMs={}",
                model,
                failureCode,
                httpStatus == null ? "unknown" : httpStatus,
                elapsedMillis
        );
        log.debug("Voice reply text model failure detail model={}", model, exception);
        return new LargeLanguageModelException(failureCode, "voice LLM request failed", exception);
    }

    private String mapHttpFailureCode(int status) {
        if (status == 400) {
            return "LLM_INVALID_REQUEST";
        }
        if (status == 401 || status == 403) {
            return "LLM_AUTH_ERROR";
        }
        if (status == 429) {
            return "LLM_RATE_LIMITED";
        }
        return "LLM_PROVIDER_ERROR";
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> targetType) {
        Throwable current = throwable;
        while (current != null) {
            if (targetType.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private long elapsedMillis(long startedAt) {
        return Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    private int codePointLength(String value) {
        return value == null ? 0 : value.codePointCount(0, value.length());
    }

    private String modelRole(boolean voiceReply) {
        return voiceReply ? "VOICE_REPLY_TEXT" : "CHAT";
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
}
