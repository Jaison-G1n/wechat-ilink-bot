package com.example.ilinkbot.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.VisionModelProperties;
import com.example.ilinkbot.model.image.VisionAnalysisResult;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class VisionModelClientTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final VisionModelClient client = new VisionModelClient(objectMapper);

    @Test
    void streamChatCompletionParsesNormalSseResponse() throws Exception {
        try (TestServer server = TestServer.start(200, """
                data: {"choices":[{"delta":{"content":"这是一张"}}]}

                data: {"choices":[{"delta":{"content":"测试图片。"}}]}

                data: [DONE]
                """)) {
            VisionAnalysisResult result = client.streamChatCompletion(request(), properties(server));

            assertThat(result.success()).isTrue();
            assertThat(result.content()).isEqualTo("这是一张测试图片。");
        }
    }

    @Test
    void streamChatCompletionSendsExpectedRequestBody() throws Exception {
        try (TestServer server = TestServer.start(200, "data: [DONE]\n")) {
            client.streamChatCompletion(request(), properties(server));

            JsonNode root = objectMapper.readTree(server.requestBody());
            assertThat(root.path("model").asText()).isEqualTo("qwen3.5-omni-plus-2026-03-15");
            assertThat(root.path("stream").asBoolean()).isTrue();
            assertThat(root.path("modalities").path(0).asText()).isEqualTo("text");
            assertThat(root.path("messages").path(0).path("content").path(0).path("image_url").path("url").asText())
                    .startsWith("data:image/png;base64,");
            assertThat(root.path("messages").path(0).path("content").path(1).path("text").asText())
                    .isEqualTo("分析图片");
            assertThat(server.requestBody()).doesNotContain("audio");
            assertThat(server.requestBody()).doesNotContain("C:\\");
            assertThat(server.authorization()).isEqualTo("Bearer fake-test-key");
        }
    }

    @Test
    void parseSseContentIgnoresUsageOnlyChunks() {
        String content = client.parseSseContent(StreamFixture.lines("""
                data: {"choices":[],"usage":{"total_tokens":100}}

                data: {"choices":[{"delta":{"content":"有效回复"}}]}

                data: [DONE]
                """));

        assertThat(content).isEqualTo("有效回复");
    }

    @Test
    void streamChatCompletionReturnsFailureForEmptyResponse() throws Exception {
        try (TestServer server = TestServer.start(200, "data: [DONE]\n")) {
            VisionAnalysisResult result = client.streamChatCompletion(request(), properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(VisionModelClient.ERROR_EMPTY_RESPONSE);
        }
    }

    @Test
    void streamChatCompletionMaps401() throws Exception {
        assertStatusMapsToError(401, VisionModelClient.ERROR_AUTH);
    }

    @Test
    void streamChatCompletionMaps403() throws Exception {
        assertStatusMapsToError(403, VisionModelClient.ERROR_FORBIDDEN);
    }

    @Test
    void streamChatCompletionMaps429() throws Exception {
        assertStatusMapsToError(429, VisionModelClient.ERROR_RATE_LIMITED);
    }

    @Test
    void streamChatCompletionMaps500() throws Exception {
        assertStatusMapsToError(500, VisionModelClient.ERROR_SERVER);
    }

    @Test
    void streamChatCompletionReturnsTimeoutFailure() throws Exception {
        try (TestServer server = TestServer.delayed(200, "data: [DONE]\n", Duration.ofMillis(300))) {
            VisionModelProperties properties = properties(server);
            properties.setRequestTimeout(Duration.ofMillis(50));

            VisionAnalysisResult result = client.streamChatCompletion(request(), properties);

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(VisionModelClient.ERROR_TIMEOUT);
        }
    }

    private void assertStatusMapsToError(int status, String errorCode) throws Exception {
        try (TestServer server = TestServer.start(status, "{\"error\":\"masked\"}")) {
            VisionAnalysisResult result = client.streamChatCompletion(request(), properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(errorCode);
            assertThat(result.message()).doesNotContain("fake-test-key");
        }
    }

    private ModelChatRequest request() {
        return new ModelChatRequest(
                "qwen3.5-omni-plus-2026-03-15",
                List.of(new ModelMessage(
                        "user",
                        List.of(
                                ModelMessageContent.image("data:image/png;base64,AAAA"),
                                ModelMessageContent.text("分析图片")
                        )
                )),
                List.of("text"),
                true,
                new ModelStreamOptions(true)
        );
    }

    private VisionModelProperties properties(TestServer server) {
        VisionModelProperties properties = new VisionModelProperties();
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
            return delayed(status, responseBody, Duration.ZERO);
        }

        static TestServer delayed(int status, String responseBody, Duration delay) throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            TestServer testServer = new TestServer(httpServer);
            httpServer.createContext("/compatible-mode/v1/chat/completions", exchange -> {
                testServer.capture(exchange);
                if (!delay.isZero()) {
                    sleep(delay);
                }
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

        private static void sleep(Duration delay) {
            try {
                CountDownLatch latch = new CountDownLatch(1);
                latch.await(delay.toMillis(), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
