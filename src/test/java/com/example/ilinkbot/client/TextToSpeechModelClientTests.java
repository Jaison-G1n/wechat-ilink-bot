package com.example.ilinkbot.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.config.TextToSpeechProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class TextToSpeechModelClientTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final TextToSpeechModelClient client = new TextToSpeechModelClient(objectMapper);

    @Test
    void requestUsesConfiguredModelAndVoiceIdThenDownloadsHttpAudioUrl() throws Exception {
        try (TtsServer server = TtsServer.start()) {
            TextToSpeechProperties properties = properties(server);

            assertThat(client.synthesize("hello", properties).format()).isEqualTo("wav");

            JsonNode body = objectMapper.readTree(server.requestBody());
            assertThat(server.requestMethod()).isEqualTo("POST");
            assertThat(server.authorization()).isEqualTo("Bearer fake-key");
            assertThat(body.path("model").asText()).isEqualTo("qwen3-tts-instruct-flash-2026-01-26");
            assertThat(body.path("input").path("text").asText()).isEqualTo("hello");
            assertThat(body.path("input").path("voice").asText()).isEqualTo("voice-test-id");
        }
    }

    @Test
    void rejectsNonHttpAudioUrlScheme() throws Exception {
        try (TtsServer server = TtsServer.start()) {
            server.respond(200, "{\"output\":{\"audio\":{\"url\":\"file:///tmp/audio.wav\"}},\"request_id\":\"r1\"}");
            TextToSpeechProperties properties = properties(server);

            assertThatThrownBy(() -> client.synthesize("hello", properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(TextToSpeechModelClient.ERROR_UNSAFE_URL);
        }
    }

    @Test
    void missingVoiceIdDoesNotCallExternalServer() throws Exception {
        try (TtsServer server = TtsServer.start()) {
            TextToSpeechProperties properties = properties(server);
            properties.getModel().setVoiceId("");

            assertThatThrownBy(() -> client.synthesize("hello", properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(TextToSpeechModelClient.ERROR_MISSING_VOICE);

            assertThat(server.requestBody()).isNull();
        }
    }

    @Test
    void errorJsonBodyParsesCodeMessageAndRequestIdWithMaskedVoiceId() {
        TextToSpeechProperties properties = new TextToSpeechProperties();
        properties.setApiKey("fake-secret-api-key");
        properties.getModel().setVoiceId("voice-secret-id");

        TextToSpeechModelClient.TtsErrorDetails details = client.parseErrorDetails(
                """
                        {
                          "request_id": "request-1",
                          "code": "BadRequest.VoiceNotFound",
                          "message": "Voice 'voice-secret-id' not found for key fake-secret-api-key"
                        }
                        """,
                properties
        );

        assertThat(details.requestId()).isEqualTo("request-1");
        assertThat(details.code()).isEqualTo("BadRequest.VoiceNotFound");
        assertThat(details.message()).contains("voic****t-id");
        assertThat(details.message()).doesNotContain("voice-secret-id");
        assertThat(details.message()).doesNotContain("fake-secret-api-key");
    }

    @Test
    void nonJsonErrorBodyIsTruncatedAndDoesNotThrow() {
        TextToSpeechProperties properties = new TextToSpeechProperties();
        String body = "x".repeat(600);

        TextToSpeechModelClient.TtsErrorDetails details = client.parseErrorDetails(body, properties);

        assertThat(details.code()).isBlank();
        assertThat(details.requestId()).isBlank();
        assertThat(details.message()).hasSize(500);
    }

    @Test
    void httpErrorExceptionDoesNotContainApiKey() throws Exception {
        try (TtsServer server = TtsServer.start()) {
            server.respond(400, "{\"code\":\"BadRequest\",\"message\":\"bad fake-key\",\"request_id\":\"r1\"}");
            TextToSpeechProperties properties = properties(server);

            assertThatThrownBy(() -> client.synthesize("hello", properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(TextToSpeechModelClient.ERROR_INVALID_PARAMETER)
                    .hasMessageNotContaining("fake-key");
        }
    }

    @Test
    void inputLengthInvalidParameterMapsToTextTooLong() throws Exception {
        try (TtsServer server = TtsServer.start()) {
            server.respond(400, """
                    {
                      "request_id": "r-length",
                      "code": "InvalidParameter",
                      "message": "Range of input length should be [0, 600]"
                    }
                    """);
            TextToSpeechProperties properties = properties(server);

            assertThatThrownBy(() -> client.synthesize("hello", properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(TextToSpeechModelClient.ERROR_TEXT_TOO_LONG);
        }
    }

    @Test
    void requestTimeoutMapsToNetworkError() throws Exception {
        try (TtsServer server = TtsServer.start()) {
            server.delayMillis(300);
            TextToSpeechProperties properties = properties(server);
            properties.getRequest().setTimeout(Duration.ofMillis(50));

            assertThatThrownBy(() -> client.synthesize("hello", properties))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(TextToSpeechModelClient.ERROR_NETWORK);
        }
    }

    private TextToSpeechProperties properties(TtsServer server) {
        TextToSpeechProperties properties = new TextToSpeechProperties();
        properties.setEnabled(true);
        properties.setApiKey("fake-key");
        properties.setBaseUrl(server.baseUrl());
        properties.getModel().setVoiceId("voice-test-id");
        properties.getRequest().setTimeout(Duration.ofSeconds(1));
        return properties;
    }

    private static final class TtsServer implements AutoCloseable {

        private final HttpServer server;

        private volatile String requestBody;

        private volatile String requestMethod;

        private volatile String authorization;

        private volatile int responseStatus = 200;

        private volatile String responseBody;

        private volatile long delayMillis;

        private TtsServer(HttpServer server) {
            this.server = server;
        }

        static TtsServer start() throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            TtsServer ttsServer = new TtsServer(httpServer);
            httpServer.createContext("/services/aigc/multimodal-generation/generation", ttsServer::handle);
            httpServer.createContext("/audio.wav", ttsServer::handleAudio);
            httpServer.start();
            return ttsServer;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String requestBody() {
            return requestBody;
        }

        String requestMethod() {
            return requestMethod;
        }

        String authorization() {
            return authorization;
        }

        void respond(int status, String body) {
            responseStatus = status;
            responseBody = body;
        }

        void delayMillis(long delayMillis) {
            this.delayMillis = delayMillis;
        }

        private void handle(HttpExchange exchange) throws IOException {
            requestMethod = exchange.getRequestMethod();
            authorization = exchange.getRequestHeaders().getFirst("Authorization");
            requestBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException(e);
                }
            }
            String bodyText = responseBody == null
                    ? "{\"output\":{\"audio\":{\"url\":\"" + baseUrl() + "/audio.wav\"}},\"request_id\":\"r1\"}"
                    : responseBody;
            byte[] body = bodyText.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        }

        private void handleAudio(HttpExchange exchange) throws IOException {
            byte[] body = minimalWav();
            exchange.getResponseHeaders().add("Content-Type", "audio/wav");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        }

        private byte[] minimalWav() {
            return new byte[]{
                    'R', 'I', 'F', 'F', 36, 0, 0, 0, 'W', 'A', 'V', 'E',
                    'f', 'm', 't', ' ', 16, 0, 0, 0, 1, 0, 1, 0,
                    (byte) 0xC0, 0x5D, 0, 0, (byte) 0x80, (byte) 0xBB, 0, 0,
                    2, 0, 16, 0, 'd', 'a', 't', 'a', 0, 0, 0, 0
            };
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
