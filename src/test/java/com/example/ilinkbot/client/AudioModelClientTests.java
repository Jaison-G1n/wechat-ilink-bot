package com.example.ilinkbot.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.model.audio.AudioAnalysisResult;
import com.example.ilinkbot.model.multimodal.ModelChatRequest;
import com.example.ilinkbot.model.multimodal.ModelMessage;
import com.example.ilinkbot.model.multimodal.ModelMessageContent;
import com.example.ilinkbot.model.multimodal.ModelStreamOptions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class AudioModelClientTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final AudioModelClient client = new AudioModelClient(objectMapper);

    @Test
    void streamTextSendsInputAudioRequestBody() throws Exception {
        try (TestServer server = TestServer.start(200, """
                data: {"choices":[{"delta":{"content":"听起来不错"}}]}

                data: [DONE]
                """)) {
            AudioProperties.ModelConfig properties = properties(server);

            AudioAnalysisResult result = client.streamText(request(), properties);

            assertThat(result.success()).isTrue();
            assertThat(result.content()).isEqualTo("听起来不错");
            JsonNode root = objectMapper.readTree(server.requestBody());
            JsonNode content = root.path("messages").path(0).path("content").path(0);
            assertThat(content.path("type").asText()).isEqualTo("input_audio");
            assertThat(content.path("input_audio").path("data").asText()).startsWith("data:audio/mp3;base64,");
            assertThat(content.path("input_audio").path("format").asText()).isEqualTo("mp3");
            assertThat(server.authorization()).isEqualTo("Bearer fake-test-key");
            assertThat(server.requestBody()).doesNotContain("C:\\");
        }
    }

    @Test
    void streamTextMapsRateLimitFailure() throws Exception {
        try (TestServer server = TestServer.start(429, "{\"error\":\"rate\"}")) {
            AudioAnalysisResult result = client.streamText(request(), properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(AudioModelClient.ERROR_RATE_LIMITED);
            assertThat(result.message()).doesNotContain("fake-test-key");
        }
    }

    private ModelChatRequest request() {
        return new ModelChatRequest(
                "qwen3.5-omni-plus-2026-03-15",
                List.of(new ModelMessage(
                        "user",
                        List.of(
                                ModelMessageContent.audio("data:audio/mp3;base64,AAAA", "mp3"),
                                ModelMessageContent.text("分析语音")
                        )
                )),
                List.of("text"),
                true,
                new ModelStreamOptions(true)
        );
    }

    private AudioProperties.ModelConfig properties(TestServer server) {
        AudioProperties.ModelConfig properties = new AudioProperties.ModelConfig();
        properties.setEnabled(true);
        properties.setApiKey("fake-test-key");
        properties.setBaseUrl(server.baseUrl() + "/compatible-mode/v1");
        properties.setModel("qwen3.5-omni-plus-2026-03-15");
        properties.setConnectTimeout(Duration.ofSeconds(1));
        properties.setRequestTimeout(Duration.ofSeconds(2));
        return properties;
    }

    private static final class TestServer implements AutoCloseable {

        private final HttpServer server;

        private volatile String requestBody;

        private volatile String authorization;

        private TestServer(HttpServer server) {
            this.server = server;
        }

        static TestServer start(int status, String responseBody) throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            TestServer testServer = new TestServer(httpServer);
            httpServer.createContext("/compatible-mode/v1/chat/completions", exchange -> {
                testServer.capture(exchange);
                byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream; charset=utf-8");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            httpServer.start();
            return testServer;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String requestBody() {
            return requestBody;
        }

        String authorization() {
            return authorization;
        }

        private void capture(HttpExchange exchange) throws IOException {
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
