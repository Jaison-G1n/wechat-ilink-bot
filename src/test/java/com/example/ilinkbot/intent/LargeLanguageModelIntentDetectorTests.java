package com.example.ilinkbot.intent;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.IntentModelProperties;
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

class LargeLanguageModelIntentDetectorTests {

    @Test
    void parsesFileGenerationIntent() {
        SemanticTextIntent intent = detector.parseIntent("{\"intent\":\"FILE_GENERATION\",\"text\":\"生成项目周报Word文件\"}");
        assertThat(intent.type()).isEqualTo(SemanticTextIntentType.FILE_GENERATION);
        assertThat(intent.text()).isEqualTo("生成项目周报Word文件");
    }

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final LargeLanguageModelIntentDetector detector = new LargeLanguageModelIntentDetector(
            WebClient.builder(),
            new IntentModelProperties(),
            objectMapper
    );

    @Test
    void parsesPlainJsonIntent() {
        SemanticTextIntent intent = detector.parseIntent("""
                {"intent":"VOICE_REPLY","text":"南京邮电大学"}
                """);

        assertThat(intent.type()).isEqualTo(SemanticTextIntentType.VOICE_REPLY);
        assertThat(intent.text()).isEqualTo("南京邮电大学");
    }

    @Test
    void parsesFencedJsonIntent() {
        SemanticTextIntent intent = detector.parseIntent("""
                ```json
                {"intent":"IMAGE_GENERATION","text":"小狗在海边冲浪"}
                ```
                """);

        assertThat(intent.type()).isEqualTo(SemanticTextIntentType.IMAGE_GENERATION);
        assertThat(intent.text()).isEqualTo("小狗在海边冲浪");
    }

    @Test
    void invalidJsonFallsBackToChat() {
        SemanticTextIntent intent = detector.parseIntent("我觉得应该聊天");

        assertThat(intent.type()).isEqualTo(SemanticTextIntentType.CHAT);
    }

    @Test
    void parsesReadTextIntent() {
        SemanticTextIntent intent = detector.parseIntent("""
                {"intent":"READ_TEXT","text":"南京邮电大学"}
                """);

        assertThat(intent.type()).isEqualTo(SemanticTextIntentType.READ_TEXT);
        assertThat(intent.text()).isEqualTo("南京邮电大学");
    }

    @Test
    void detectUsesDedicatedIntentModelAndSmallTokenLimit() throws Exception {
        try (IntentServer server = IntentServer.start()) {
            IntentModelProperties properties = new IntentModelProperties();
            properties.setApiKey("fake-key");
            properties.setBaseUrl(server.baseUrl());
            properties.setModel("qwen-flash");
            properties.setTimeout(Duration.ofSeconds(1));
            properties.setMaxTokens(88);
            LargeLanguageModelIntentDetector detector = new LargeLanguageModelIntentDetector(
                    WebClient.builder(),
                    properties,
                    objectMapper
            );

            SemanticTextIntent intent = detector.detect("朗读南京邮电大学");

            assertThat(intent.type()).isEqualTo(SemanticTextIntentType.READ_TEXT);
            JsonNode request = objectMapper.readTree(server.requestBody());
            assertThat(request.path("model").asText()).isEqualTo("qwen-flash");
            assertThat(request.path("max_tokens").asInt()).isEqualTo(88);
            assertThat(request.path("temperature").asDouble()).isEqualTo(0.0);
        }
    }

    @Test
    void defaultIntentModelIsFastGeneralModel() {
        IntentModelProperties properties = new IntentModelProperties();

        assertThat(properties.getModel()).isEqualTo("qwen-flash");
        assertThat(properties.getTimeout()).isEqualTo(Duration.ofSeconds(5));
    }

    private static final class IntentServer implements AutoCloseable {

        private final HttpServer server;

        private volatile String requestBody;

        private IntentServer(HttpServer server) {
            this.server = server;
        }

        static IntentServer start() throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            IntentServer intentServer = new IntentServer(httpServer);
            httpServer.createContext("/chat/completions", intentServer::handle);
            httpServer.start();
            return intentServer;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String requestBody() {
            return requestBody;
        }

        private void handle(HttpExchange exchange) throws IOException {
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            byte[] body = """
                    {"choices":[{"message":{"content":"{\\"intent\\":\\"READ_TEXT\\",\\"text\\":\\"南京邮电大学\\"}"}}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
