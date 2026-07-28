package com.example.ilinkbot.client.nutrition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.client.TianapiNutritionClient;
import com.example.ilinkbot.config.NutritionProperties;
import com.example.ilinkbot.exception.TianapiNutritionException;
import com.example.ilinkbot.model.nutrition.FoodNutrition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class TianapiNutritionClientTests {

    @Test
    void postsFormAndParsesNutritionListWithoutLeakingKey(CapturedOutput output) throws Exception {
        try (NutritionServer server = NutritionServer.start()) {
            AtomicReference<String> body = new AtomicReference<>();
            server.respond(200, exchange -> {
                body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                return """
                        {"code":200,"msg":"success","result":{"list":[
                          {"name":"鸡胸肉","type":"禽肉类","rl":"133","dbz":"19.4","zf":"5","shhf":"2.5","ssxw":"0"}
                        ]}}
                        """;
            });

            List<FoodNutrition> foods = client(server, Duration.ofSeconds(2)).searchFood("鸡胸肉");

            assertThat(foods).hasSize(1);
            assertThat(foods.getFirst().calories()).isEqualByComparingTo("133");
            assertThat(body.get()).contains("key=secret-test-key", "word=%E9%B8%A1%E8%83%B8%E8%82%89");
            assertThat(output).doesNotContain("secret-test-key", "鸡胸肉");
        }
    }

    @Test
    void mapsEmptyResultAndBusinessFailure() throws Exception {
        try (NutritionServer empty = NutritionServer.start(); NutritionServer limited = NutritionServer.start()) {
            empty.respond(200, ignored -> "{\"code\":250,\"msg\":\"no result\"}");
            limited.respond(200, ignored -> "{\"code\":130,\"msg\":\"limited\"}");

            assertThat(client(empty, Duration.ofSeconds(2)).searchFood("未知食材")).isEmpty();
            assertThatThrownBy(() -> client(limited, Duration.ofSeconds(2)).searchFood("鸡蛋"))
                    .isInstanceOfSatisfying(TianapiNutritionException.class,
                            exception -> assertThat(exception.errorCode()).isEqualTo("NUTRITION_API_RATE_LIMITED"));
        }
    }

    @Test
    void mapsTimeoutAndHttpFailure() throws Exception {
        try (NutritionServer slow = NutritionServer.start(); NutritionServer failed = NutritionServer.start()) {
            slow.respond(200, exchange -> {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                return "{\"code\":250}";
            });
            failed.respond(503, ignored -> "unavailable");

            assertThatThrownBy(() -> client(slow, Duration.ofMillis(50)).searchFood("鸡蛋"))
                    .isInstanceOfSatisfying(TianapiNutritionException.class,
                            exception -> assertThat(exception.errorCode()).isEqualTo("NUTRITION_API_TIMEOUT"));
            assertThatThrownBy(() -> client(failed, Duration.ofSeconds(2)).searchFood("鸡蛋"))
                    .isInstanceOfSatisfying(TianapiNutritionException.class,
                            exception -> assertThat(exception.errorCode()).isEqualTo("NUTRITION_API_ERROR"));
        }
    }

    /** 创建指向本地测试服务器的客户端。 */
    private TianapiNutritionClient client(NutritionServer server, Duration timeout) {
        NutritionProperties properties = new NutritionProperties();
        properties.setBaseUrl(server.baseUrl());
        properties.setApiKey("secret-test-key");
        properties.setTimeout(timeout);
        return new TianapiNutritionClient(properties, new ObjectMapper());
    }

    private static final class NutritionServer implements AutoCloseable {
        private final HttpServer server;

        private NutritionServer(HttpServer server) {
            this.server = server;
        }

        static NutritionServer start() throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.start();
            return new NutritionServer(server);
        }

        void respond(int status, ResponseBody body) {
            server.createContext("/nutrient/index", exchange -> {
                byte[] bytes = body.body(exchange).getBytes(StandardCharsets.UTF_8);
                try {
                    exchange.sendResponseHeaders(status, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } catch (IOException ignored) {
                    // A timed-out client may close the socket first.
                } finally {
                    exchange.close();
                }
            });
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    @FunctionalInterface
    private interface ResponseBody {
        String body(HttpExchange exchange) throws IOException;
    }
}
