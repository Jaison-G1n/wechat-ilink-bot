package com.example.ilinkbot.service;

import com.example.ilinkbot.config.DeepSeekProperties;
import com.example.ilinkbot.model.deepseek.ChatMessage;
import com.example.ilinkbot.model.deepseek.ChatRequest;
import com.example.ilinkbot.model.deepseek.ChatResponse;
import com.example.ilinkbot.model.deepseek.Choice;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;

@Slf4j
@Service
@RequiredArgsConstructor
public class DeepSeekService implements ChatService {

    private static final String FALLBACK_REPLY = "AI服务暂时不可用，请稍后再试";

    private final WebClient.Builder webClientBuilder;

    private final DeepSeekProperties properties;

    @Override
    public String chat(String message) {
        if (!StringUtils.hasText(properties.getApiKey())) {
            log.error("DeepSeek API Key 未配置");
            return FALLBACK_REPLY;
        }

        try {
            log.info("调用DeepSeek");
            ChatResponse response = webClientBuilder
                    .baseUrl(properties.getBaseUrl())
                    .build()
                    .post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .bodyValue(buildRequest(message))
                    .retrieve()
                    .bodyToMono(ChatResponse.class)
                    .timeout(properties.getTimeout())
                    .onErrorResume(WebClientResponseException.class, this::handleHttpError)
                    .block();

            String reply = extractReply(response);
            if (!StringUtils.hasText(reply)) {
                log.error("DeepSeek 返回为空");
                return FALLBACK_REPLY;
            }

            log.info("AI回复: {}", reply);
            return reply;
        } catch (RuntimeException e) {
            log.error("调用DeepSeek失败", e);
            return FALLBACK_REPLY;
        }
    }

    private ChatRequest buildRequest(String message) {
        return new ChatRequest(
                properties.getModel(),
                List.of(
                        new ChatMessage("system", properties.getSystemPrompt()),
                        new ChatMessage("user", message)
                ),
                properties.getTemperature()
        );
    }

    private Mono<ChatResponse> handleHttpError(WebClientResponseException e) {
        log.error("DeepSeek HTTP 调用失败 status={}", e.getStatusCode(), e);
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
}
