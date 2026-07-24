package com.example.ilinkbot.client.weather;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.WeatherProperties;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class QWeatherClientTests {

    @Test
    void queriesCurrentWeatherWithApiKeyHeaderOnly(CapturedOutput output) throws Exception {
        try (WeatherServer server = WeatherServer.start()) {
            AtomicReference<String> rawQuery = new AtomicReference<>();
            AtomicReference<String> apiKey = new AtomicReference<>();
            server.json("/geo/v2/city/lookup", 200, exchange -> {
                capture(exchange, rawQuery, apiKey);
                return """
                        {"code":"200","location":[{"id":"101190101","name":"南京","adm1":"江苏"}]}
                        """;
            });
            server.json("/v7/weather/now", 200, exchange -> {
                capture(exchange, rawQuery, apiKey);
                return """
                        {"code":"200","now":{"obsTime":"2026-07-22T16:00+08:00","text":"多云","temp":"31","feelsLike":"34","humidity":"70","windDir":"东南风","windScale":"3","precip":"0.0"}}
                        """;
            });

            WeatherResult result = client(server, Duration.ofSeconds(2))
                    .query("南京", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22));

            assertThat(result.success()).isTrue();
            assertThat(result.location()).isEqualTo("南京");
            assertThat(result.date()).isEqualTo("2026-07-22");
            assertThat(result.weather()).isEqualTo("多云");
            assertThat(result.temperatureCelsius()).isEqualTo("31");
            assertThat(apiKey).hasValue("secret-test-key");
            assertThat(rawQuery.get()).doesNotContain("secret-test-key", "key", "apikey");
            assertThat(output).doesNotContain("secret-test-key");
        }
    }

    @Test
    void queriesFutureDailyForecastAndSelectsRequestedDate() throws Exception {
        try (WeatherServer server = WeatherServer.start()) {
            server.json("/geo/v2/city/lookup", 200, ignored -> """
                    {"code":"200","location":[{"id":"101190101","name":"南京","adm1":"江苏"}]}
                    """);
            server.json("/v7/weather/30d", 200, ignored -> """
                    {"code":"200","daily":[
                      {"fxDate":"2026-07-23","textDay":"晴","textNight":"多云","tempMin":"25","tempMax":"34","humidity":"62","windDirDay":"东风","windScaleDay":"3-4","precip":"0.0"},
                      {"fxDate":"2026-07-24","textDay":"小雨","textNight":"中雨","tempMin":"24","tempMax":"30","humidity":"85","windDirDay":"东北风","windScaleDay":"4","precip":"8.0"}
                    ]}
                    """);

            WeatherResult result = client(server, Duration.ofSeconds(2))
                    .query("南京", LocalDate.of(2026, 7, 24), LocalDate.of(2026, 7, 22));

            assertThat(result.success()).isTrue();
            assertThat(result.weather()).isEqualTo("小雨转中雨");
            assertThat(result.minimumTemperatureCelsius()).isEqualTo("24");
            assertThat(result.maximumTemperatureCelsius()).isEqualTo("30");
        }
    }

    @Test
    void returnsLocationNotFoundWhenLookupHasNoMatches() throws Exception {
        try (WeatherServer server = WeatherServer.start()) {
            server.json("/geo/v2/city/lookup", 200, ignored -> "{" + "\"code\":\"200\",\"location\":[]}" );

            WeatherResult result = client(server, Duration.ofSeconds(2))
                    .query("不存在地点", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo("LOCATION_NOT_FOUND");
        }
    }

    @Test
    void decodesGzipEncodedResponses() throws Exception {
        try (WeatherServer server = WeatherServer.start()) {
            server.gzipJson("/geo/v2/city/lookup", 200, ignored -> """
                    {"code":"200","location":[{"id":"101210101","name":"\u676d\u5dde","adm1":"\u6d59\u6c5f"}]}
                    """);
            server.gzipJson("/v7/weather/now", 200, ignored -> """
                    {"code":"200","now":{"obsTime":"2026-07-23T09:00+08:00","text":"\u6674","temp":"33","feelsLike":"36","humidity":"60","windDir":"\u4e1c\u98ce","windScale":"3","precip":"0.0"}}
                    """);

            WeatherResult result = client(server, Duration.ofSeconds(2))
                    .query("\u676d\u5dde", LocalDate.of(2026, 7, 23), LocalDate.of(2026, 7, 23));

            assertThat(result.success()).isTrue();
            assertThat(result.location()).isEqualTo("\u676d\u5dde");
            assertThat(result.weather()).isEqualTo("\u6674");
            assertThat(result.temperatureCelsius()).isEqualTo("33");
        }
    }

    @Test
    void mapsRequestTimeoutToStructuredFailure() throws Exception {
        try (WeatherServer server = WeatherServer.start()) {
            server.handler("/geo/v2/city/lookup", exchange -> {
                try {
                    Thread.sleep(300);
                    respond(exchange, 200, "{\"code\":\"200\",\"location\":[]}");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                } catch (IOException ignored) {
                    // The timed-out client can close the socket before the fixture responds.
                }
            });

            WeatherResult result = client(server, Duration.ofMillis(50))
                    .query("南京", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22));

            assertThat(result.success()).isFalse();
            assertThat(result.errorCode()).isEqualTo("WEATHER_TIMEOUT");
        }
    }

    @Test
    void mapsRateLimitAndOtherHttpErrors() throws Exception {
        try (WeatherServer rateLimited = WeatherServer.start(); WeatherServer unavailable = WeatherServer.start()) {
            rateLimited.json("/geo/v2/city/lookup", 429, ignored -> "{\"code\":\"429\"}");
            unavailable.json("/geo/v2/city/lookup", 503, ignored -> "{\"code\":\"503\"}");

            WeatherResult limited = client(rateLimited, Duration.ofSeconds(2))
                    .query("南京", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22));
            WeatherResult failed = client(unavailable, Duration.ofSeconds(2))
                    .query("南京", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22));

            assertThat(limited.errorCode()).isEqualTo("WEATHER_RATE_LIMITED");
            assertThat(failed.errorCode()).isEqualTo("WEATHER_API_ERROR");
            assertThat(failed.errorMessage()).doesNotContain("secret-test-key");
        }
    }

    private QWeatherClient client(WeatherServer server, Duration timeout) {
        WeatherProperties properties = new WeatherProperties();
        properties.setApiHost(server.baseUrl());
        properties.setApiKey("secret-test-key");
        properties.setTimeout(timeout);
        return new QWeatherClient(properties, new ObjectMapper());
    }

    private static void capture(
            HttpExchange exchange,
            AtomicReference<String> rawQuery,
            AtomicReference<String> apiKey
    ) {
        rawQuery.set(exchange.getRequestURI().getRawQuery());
        apiKey.set(exchange.getRequestHeaders().getFirst("X-QW-Api-Key"));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void respondGzip(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = gzip(body);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Content-Encoding", "gzip");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static byte[] gzip(String body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static final class WeatherServer implements AutoCloseable {
        private final HttpServer server;

        private WeatherServer(HttpServer server) {
            this.server = server;
        }

        static WeatherServer start() throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.start();
            return new WeatherServer(server);
        }

        void json(String path, int status, JsonBody body) {
            handler(path, exchange -> respond(exchange, status, body.body(exchange)));
        }

        void gzipJson(String path, int status, JsonBody body) {
            handler(path, exchange -> respondGzip(exchange, status, body.body(exchange)));
        }

        void handler(String path, HttpHandler handler) {
            server.createContext(path, handler);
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
    private interface JsonBody {
        String body(HttpExchange exchange) throws IOException;
    }
}
