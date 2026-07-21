package com.example.ilinkbot.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.ImageGenerationModelProperties;
import com.example.ilinkbot.model.image.generation.ImageGenerationSubmitResult;
import com.example.ilinkbot.model.image.generation.ImageGenerationTaskResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ImageGenerationModelClientTests {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final ImageGenerationModelClient client = new ImageGenerationModelClient(objectMapper);

    @Test
    void submitSendsExpectedAsyncRequestAndParsesTaskId() throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.submitResponse(200, """
                    {"output":{"task_status":"PENDING","task_id":"test-task-id"},"request_id":"test-request-id"}
                    """);

            ImageGenerationSubmitResult result = client.submit("一只猫", properties(server));

            assertThat(result.success()).isTrue();
            assertThat(result.taskId()).isEqualTo("test-task-id");
            assertThat(server.submitMethod()).isEqualTo("POST");
            assertThat(server.submitAuthorization()).isEqualTo("Bearer fake-test-key");
            assertThat(server.submitAsyncHeader()).isEqualTo("enable");
            JsonNode body = objectMapper.readTree(server.submitBody());
            assertThat(body.path("model").asText()).isEqualTo("wanx-v1");
            assertThat(body.path("input").path("prompt").asText()).isEqualTo("一只猫");
            assertThat(body.path("parameters").path("n").asInt()).isEqualTo(1);
            assertThat(server.submitBody()).doesNotContain("ref_img");
        }
    }

    @Test
    void submitUsesRequestedSizeWhenPresent() throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.submitResponse(200, """
                    {"output":{"task_status":"PENDING","task_id":"test-task-id"},"request_id":"test-request-id"}
                    """);

            client.submit("一只猫", "1280*720", properties(server));

            JsonNode body = objectMapper.readTree(server.submitBody());
            assertThat(body.path("parameters").path("size").asText()).isEqualTo("1280*720");
        }
    }

    @Test
    void submitFailsWhenTaskIdMissing() throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.submitResponse(200, "{\"output\":{\"task_status\":\"PENDING\"},\"request_id\":\"rid\"}");

            ImageGenerationSubmitResult result = client.submit("一只猫", properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(ImageGenerationModelClient.ERROR_INVALID_RESPONSE);
        }
    }

    @Test
    void waitForCompletionPollsPendingRunningSucceeded() throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.taskResponses(
                    "{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"PENDING\"},\"request_id\":\"r1\"}",
                    "{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"RUNNING\"},\"request_id\":\"r2\"}",
                    "{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"SUCCEEDED\",\"results\":[{\"url\":\"https://example.com/image.png\"}]},\"request_id\":\"r3\"}"
            );

            ImageGenerationTaskResult result = client.waitForCompletion("test-task-id", properties(server));

            assertThat(result.success()).isTrue();
            assertThat(result.imageUrls()).containsExactly("https://example.com/image.png");
            assertThat(server.taskRequestCount()).isEqualTo(3);
        }
    }

    @Test
    void waitForCompletionStopsOnFailedStatus() throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.taskResponses("{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"FAILED\",\"message\":\"masked\"},\"request_id\":\"r1\"}");

            ImageGenerationTaskResult result = client.waitForCompletion("test-task-id", properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(ImageGenerationModelClient.ERROR_TASK_FAILED);
            assertThat(server.taskRequestCount()).isEqualTo(1);
        }
    }

    @Test
    void waitForCompletionStopsOnCanceledAndUnknown() throws Exception {
        assertTerminalStatus("CANCELED", ImageGenerationModelClient.ERROR_TASK_CANCELED);
        assertTerminalStatus("UNKNOWN", ImageGenerationModelClient.ERROR_TASK_UNKNOWN);
    }

    @Test
    void waitForCompletionReturnsTimeout() throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.taskResponses("{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"PENDING\"},\"request_id\":\"r1\"}");
            ImageGenerationModelProperties properties = properties(server);
            properties.setTaskTimeout(Duration.ofMillis(15));
            properties.setPollInterval(Duration.ofMillis(5));

            ImageGenerationTaskResult result = client.waitForCompletion("test-task-id", properties);

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(ImageGenerationModelClient.ERROR_TIMEOUT);
        }
    }

    @Test
    void submitMapsHttpFailures() throws Exception {
        assertSubmitStatusMaps(401, ImageGenerationModelClient.ERROR_AUTH);
        assertSubmitStatusMaps(403, ImageGenerationModelClient.ERROR_FORBIDDEN);
        assertSubmitStatusMaps(404, ImageGenerationModelClient.ERROR_NOT_FOUND);
        assertSubmitStatusMaps(429, ImageGenerationModelClient.ERROR_RATE_LIMITED);
        assertSubmitStatusMaps(500, ImageGenerationModelClient.ERROR_SERVER);
    }

    private void assertTerminalStatus(String status, String errorCode) throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.taskResponses("{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"" + status + "\"},\"request_id\":\"r1\"}");

            ImageGenerationTaskResult result = client.waitForCompletion("test-task-id", properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(errorCode);
            assertThat(server.taskRequestCount()).isEqualTo(1);
        }
    }

    private void assertSubmitStatusMaps(int status, String errorCode) throws Exception {
        try (ImageGenerationModelServer server = ImageGenerationModelServer.start()) {
            server.submitResponse(status, "{\"message\":\"masked\"}");

            ImageGenerationSubmitResult result = client.submit("一只猫", properties(server));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo(errorCode);
            assertThat(result.errorMessage()).doesNotContain("fake-test-key");
        }
    }

    private ImageGenerationModelProperties properties(ImageGenerationModelServer server) {
        ImageGenerationModelProperties properties = new ImageGenerationModelProperties();
        properties.setEnabled(true);
        properties.setApiKey("fake-test-key");
        properties.setWorkspaceHost(server.baseUrl());
        properties.setModel("wanx-v1");
        properties.setSubmitPath("/api/v1/services/aigc/text2image/image-synthesis");
        properties.setTaskPathPrefix("/api/v1/tasks/");
        properties.setPollInterval(Duration.ofMillis(1));
        properties.setTaskTimeout(Duration.ofMillis(100));
        properties.setConnectTimeout(Duration.ofSeconds(1));
        properties.setDefaultCount(1);
        return properties;
    }

    private static final class ImageGenerationModelServer implements AutoCloseable {

        private final HttpServer server;

        private volatile int submitStatus = 200;

        private volatile String submitResponse = "{}";

        private volatile String submitBody;

        private volatile String submitMethod;

        private volatile String submitAuthorization;

        private volatile String submitAsyncHeader;

        private final List<String> taskResponses = new ArrayList<>();

        private final AtomicInteger taskRequestCount = new AtomicInteger();

        private ImageGenerationModelServer(HttpServer server) {
            this.server = server;
        }

        static ImageGenerationModelServer start() throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            ImageGenerationModelServer modelServer = new ImageGenerationModelServer(httpServer);
            httpServer.createContext("/api/v1/services/aigc/text2image/image-synthesis", modelServer::handleSubmit);
            httpServer.createContext("/api/v1/tasks/test-task-id", modelServer::handleTask);
            httpServer.start();
            return modelServer;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        void submitResponse(int status, String body) {
            this.submitStatus = status;
            this.submitResponse = body;
        }

        void taskResponses(String... bodies) {
            taskResponses.clear();
            taskResponses.addAll(List.of(bodies));
        }

        int taskRequestCount() {
            return taskRequestCount.get();
        }

        String submitBody() {
            return submitBody;
        }

        String submitMethod() {
            return submitMethod;
        }

        String submitAuthorization() {
            return submitAuthorization;
        }

        String submitAsyncHeader() {
            return submitAsyncHeader;
        }

        private void handleSubmit(HttpExchange exchange) throws IOException {
            submitMethod = exchange.getRequestMethod();
            submitAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            submitAsyncHeader = exchange.getRequestHeaders().getFirst("X-DashScope-Async");
            submitBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            write(exchange, submitStatus, submitResponse);
        }

        private void handleTask(HttpExchange exchange) throws IOException {
            int index = taskRequestCount.getAndIncrement();
            String body = taskResponses.isEmpty()
                    ? "{\"output\":{\"task_id\":\"test-task-id\",\"task_status\":\"PENDING\"}}"
                    : taskResponses.get(Math.min(index, taskResponses.size() - 1));
            write(exchange, 200, body);
        }

        private void write(HttpExchange exchange, int status, String body) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
