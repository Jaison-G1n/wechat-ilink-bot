package com.example.ilinkbot.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.config.VoiceReplyProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;

class LargeLanguageModelServiceTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void voiceChatUsesDedicatedModelPromptAndTopLevelThinkingFlag() throws Exception {
        try (LlmServer server = LlmServer.start(200, 0, successResponse())) {
            LargeLanguageModelService service = service(server, voiceProperties());

            assertThat(service.voiceChat("introduce NJUPT")).isEqualTo("ok");

            JsonNode request = objectMapper.readTree(server.requestBody());
            assertThat(request.path("model").asText()).isEqualTo("qwen3.5-flash-2026-02-23");
            assertThat(request.path("enable_thinking").isBoolean()).isTrue();
            assertThat(request.path("enable_thinking").asBoolean()).isFalse();
            assertThat(request.path("max_tokens").asInt()).isEqualTo(384);
            assertThat(request.path("messages").get(0).path("content").asText())
                    .contains("Markdown")
                    .contains("emoji")
                    .contains("180 到 240")
                    .contains("不反问");
        }
    }

    @Test
    void normalChatKeepsNormalModelAndDoesNotSendVoiceThinkingFlag() throws Exception {
        try (LlmServer server = LlmServer.start(200, 0, successResponse())) {
            LargeLanguageModelService service = service(server, voiceProperties());

            assertThat(service.chat("introduce NJUPT")).isEqualTo("ok");

            JsonNode request = objectMapper.readTree(server.requestBody());
            assertThat(request.path("model").asText()).isEqualTo("qwen3.7-plus");
            assertThat(request.has("enable_thinking")).isFalse();
            assertThat(request.path("messages").get(0).path("content").asText()).isEqualTo("You are the normal chat assistant.");
        }
    }

    @Test
    void filePlanningUsesDedicatedPromptAndReturnsStructuredContent() throws Exception {
        try (LlmServer server = LlmServer.start(200, 0, successResponse())) {
            LargeLanguageModelService service = service(server, voiceProperties());

            assertThat(service.planFile("生成周报", "file planning prompt")).isEqualTo("ok");

            JsonNode request = objectMapper.readTree(server.requestBody());
            assertThat(request.path("messages").get(0).path("content").asText()).isEqualTo("file planning prompt");
        }
    }

    @Test
    void filePlanningHttp400ThrowsInsteadOfReturningChatFallback() throws Exception {
        try (LlmServer server = LlmServer.start(400, 0, "{}")) {
            LargeLanguageModelService service = service(server, voiceProperties());

            assertThatThrownBy(() -> service.planFile("生成周报", "file planning prompt"))
                    .isInstanceOf(LargeLanguageModelException.class)
                    .extracting("code")
                    .isEqualTo("FILE_PLAN_PROVIDER_ERROR");
        }
    }

    @Test
    void voiceChatUsesItsOwnTimeoutInsteadOfNormalChatTimeout() throws Exception {
        try (LlmServer server = LlmServer.start(200, 200, successResponse())) {
            LargeLanguageModelProperties normalProperties = properties(server);
            normalProperties.setTimeout(Duration.ofMillis(50));
            VoiceReplyProperties voiceProperties = voiceProperties();
            voiceProperties.getLlm().setTimeoutSeconds(1);
            LargeLanguageModelService service = new LargeLanguageModelService(WebClient.builder(), normalProperties, voiceProperties);

            assertThat(service.voiceChat("introduce NJUPT")).isEqualTo("ok");
        }
    }

    @Test
    void normalChatKeepsItsOwnTimeout() throws Exception {
        try (LlmServer server = LlmServer.start(200, 200, successResponse())) {
            LargeLanguageModelProperties normalProperties = properties(server);
            normalProperties.setTimeout(Duration.ofMillis(50));
            LargeLanguageModelService service = new LargeLanguageModelService(WebClient.builder(), normalProperties, voiceProperties());

            assertThat(service.chat("introduce NJUPT")).isEqualTo("AI服务暂时不可用，请稍后再试。");
        }
    }

    @Test
    void voiceChatTimeoutMapsToLlmTimeout() throws Exception {
        try (LlmServer server = LlmServer.start(200, 1200, successResponse())) {
            VoiceReplyProperties voiceProperties = voiceProperties();
            voiceProperties.getLlm().setTimeoutSeconds(1);

            assertVoiceFailure(service(server, voiceProperties), "LLM_TIMEOUT");
        }
    }

    @Test
    void voiceChatMapsHttpFailuresToStableCodes() throws Exception {
        assertHttpFailure(400, "LLM_INVALID_REQUEST");
        assertHttpFailure(401, "LLM_AUTH_ERROR");
        assertHttpFailure(403, "LLM_AUTH_ERROR");
        assertHttpFailure(429, "LLM_RATE_LIMITED");
        assertHttpFailure(500, "LLM_PROVIDER_ERROR");
    }

    @Test
    void voiceChatRejectsEmptyContentAndNeverUsesReasoningContent() throws Exception {
        try (LlmServer server = LlmServer.start(200, 0, "{\"choices\":[{\"message\":{\"reasoning_content\":\"hidden\",\"content\":\"\"}}]}")) {
            assertVoiceFailure(service(server, voiceProperties()), "LLM_EMPTY_RESPONSE");
        }
    }

    @Test
    void blankVoiceModelDoesNotFallBackToNormalChatModel() {
        VoiceReplyProperties voiceProperties = voiceProperties();
        voiceProperties.getLlm().setModel(" ");
        LargeLanguageModelProperties normalProperties = new LargeLanguageModelProperties();
        normalProperties.setApiKey("fake-key");
        normalProperties.setModel("qwen3.7-plus");
        LargeLanguageModelService service = new LargeLanguageModelService(WebClient.builder(), normalProperties, voiceProperties);

        assertVoiceFailure(service, "LLM_INVALID_REQUEST");
    }

    @Test
    void voiceChatRejectsEnabledThinkingInsteadOfSendingAnUnsafeRequest() {
        VoiceReplyProperties voiceProperties = voiceProperties();
        voiceProperties.getLlm().setEnableThinking(true);
        LargeLanguageModelProperties normalProperties = new LargeLanguageModelProperties();
        normalProperties.setApiKey("fake-key");
        LargeLanguageModelService service = new LargeLanguageModelService(WebClient.builder(), normalProperties, voiceProperties);

        assertVoiceFailure(service, "LLM_INVALID_REQUEST");
    }

    @Test
    void defaultVoiceModelConfigurationIsStable() {
        VoiceReplyProperties.Llm llm = voiceProperties().getLlm();

        assertThat(llm.getModel()).isEqualTo("qwen3.5-flash-2026-02-23");
        assertThat(llm.isEnableThinking()).isFalse();
        assertThat(llm.timeout()).isEqualTo(Duration.ofSeconds(45));
        assertThat(llm.getMaxOutputTokens()).isEqualTo(384);
        assertThat(llm.getMaxChineseCharacters()).isEqualTo(240);
        assertThat(llm.isRetryEnabled()).isFalse();
    }

    private void assertHttpFailure(int status, String code) throws Exception {
        try (LlmServer server = LlmServer.start(status, 0, "{}")) {
            assertVoiceFailure(service(server, voiceProperties()), code);
        }
    }

    private void assertVoiceFailure(LargeLanguageModelService service, String code) {
        assertThatThrownBy(() -> service.voiceChat("introduce NJUPT"))
                .isInstanceOf(LargeLanguageModelException.class)
                .extracting("code")
                .isEqualTo(code);
    }

    private LargeLanguageModelService service(LlmServer server, VoiceReplyProperties voiceProperties) {
        return new LargeLanguageModelService(WebClient.builder(), properties(server), voiceProperties);
    }

    private LargeLanguageModelProperties properties(LlmServer server) {
        LargeLanguageModelProperties properties = new LargeLanguageModelProperties();
        properties.setApiKey("fake-key");
        properties.setBaseUrl(server.baseUrl());
        properties.setModel("qwen3.7-plus");
        properties.setSystemPrompt("You are the normal chat assistant.");
        properties.setTimeout(Duration.ofSeconds(1));
        return properties;
    }

    private VoiceReplyProperties voiceProperties() {
        return new VoiceReplyProperties();
    }

    private String successResponse() {
        return "{\"id\":\"request-1\",\"choices\":[{\"message\":{\"content\":\"ok\",\"reasoning_content\":\"hidden\"}}]}";
    }

    private static final class LlmServer implements AutoCloseable {

        private final HttpServer server;
        private final int status;
        private final long delayMillis;
        private final String responseBody;
        private volatile String requestBody;

        private LlmServer(HttpServer server, int status, long delayMillis, String responseBody) {
            this.server = server;
            this.status = status;
            this.delayMillis = delayMillis;
            this.responseBody = responseBody;
        }

        static LlmServer start(int status, long delayMillis, String responseBody) throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            LlmServer llmServer = new LlmServer(httpServer, status, delayMillis, responseBody);
            httpServer.createContext("/chat/completions", llmServer::handle);
            httpServer.start();
            return llmServer;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String requestBody() {
            return requestBody;
        }

        private void handle(HttpExchange exchange) throws IOException {
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", exception);
                }
            }
            byte[] body = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
