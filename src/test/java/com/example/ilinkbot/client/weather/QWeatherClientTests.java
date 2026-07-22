package com.example.ilinkbot.client.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.config.WeatherProperties;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.reactive.function.client.WebClient;

@ExtendWith(OutputCaptureExtension.class)
class QWeatherClientTests {

    @Test
    void lookupLocationSendsApiKeyHeaderAndDoesNotPutApiKeyInUrl(CapturedOutput output) throws Exception {
        try (WeatherServer server = WeatherServer.start(200, geoBody(), 0)) {
            QWeatherClient client = client(server.baseUrl());

            QWeatherClient.Place place = client.lookupLocation("南京").orElseThrow();

            assertThat(place.id()).isEqualTo("101010100");
            assertThat(server.requestUri()).contains("/geo/v2/city/lookup");
            assertThat(server.requestUri()).contains("location=");
            assertThat(server.requestUri()).doesNotContain("secret-key");
            assertThat(server.apiKeyHeader()).isEqualTo("secret-key");
            assertThat(output).contains("QWeather request started operation=location_lookup");
            assertThat(output).contains("QWeather request completed operation=location_lookup");
            assertThat(output).doesNotContain("secret-key");
            assertThat(output).doesNotContain("南京");
        }
    }

    @Test
    void fetch7DayForecastParsesDailyForecast() throws Exception {
        try (WeatherServer server = WeatherServer.start(200, dailyBody(), 0)) {
            QWeatherClient client = client(server.baseUrl());

            List<QWeatherClient.Daily> forecast = client.fetch7DayForecast("101010100");

            assertThat(forecast).hasSize(2);
            assertThat(forecast.getFirst().fxDate()).isEqualTo("2026-07-22");
            assertThat(forecast.getFirst().weather()).isEqualTo("晴");
        }
    }

    @Test
    void timeoutMapsToWeatherApiTimeout(CapturedOutput output) throws Exception {
        try (WeatherServer server = WeatherServer.start(200, geoBody(), 300)) {
            WeatherProperties properties = new WeatherProperties();
            properties.setApiHost(server.baseUrl());
            properties.setApiKey("secret-key");
            properties.setTimeout(Duration.ofMillis(50));
            QWeatherClient client = new QWeatherClient(WebClient.builder(), properties);

            assertThatThrownBy(() -> client.lookupLocation("南京"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(QWeatherClient.ERROR_WEATHER_API_TIMEOUT);
            assertThat(output).contains("QWeather request failed operation=location_lookup errorCode=WEATHER_API_TIMEOUT");
            assertThat(output).doesNotContain("secret-key");
            assertThat(output).doesNotContain("南京");
        }
    }

    @Test
    void httpAuthFailureMapsToWeatherApiError() throws Exception {
        try (WeatherServer server = WeatherServer.start(401, "{}", 0)) {
            QWeatherClient client = client(server.baseUrl());

            assertThatThrownBy(() -> client.lookupLocation("南京"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage(QWeatherClient.ERROR_WEATHER_API_ERROR);
        }
    }

    private QWeatherClient client(String baseUrl) {
        WeatherProperties properties = new WeatherProperties();
        properties.setApiHost(baseUrl);
        properties.setApiKey("secret-key");
        properties.setTimeout(Duration.ofSeconds(1));
        return new QWeatherClient(WebClient.builder(), properties);
    }

    private String geoBody() {
        return """
                {"code":"200","location":[{"id":"101010100","name":"南京","tz":"Asia/Shanghai"}]}
                """;
    }

    private String dailyBody() {
        return """
                {"code":"200","daily":[
                  {"fxDate":"2026-07-22","textDay":"晴","tempMin":"26","tempMax":"32","humidity":"60","pop":"10","windSpeedDay":"2.2"},
                  {"fxDate":"2026-07-23","textDay":"阵雨","tempMin":"25","tempMax":"31","humidity":"62","pop":"35","windSpeedDay":"3.1"}
                ]}
                """;
    }

    private static final class WeatherServer implements AutoCloseable {

        private final HttpServer server;
        private volatile String requestUri;
        private volatile String apiKeyHeader;

        private WeatherServer(HttpServer server) {
            this.server = server;
        }

        static WeatherServer start(int status, String body, long delayMillis) throws IOException {
            HttpServer httpServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            WeatherServer weatherServer = new WeatherServer(httpServer);
            weatherServer.register("/geo/v2/city/lookup", status, body, delayMillis);
            weatherServer.register("/v7/weather/now", status, body, delayMillis);
            weatherServer.register("/v7/weather/7d", status, body, delayMillis);
            httpServer.start();
            return weatherServer;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String requestUri() {
            return requestUri == null ? "" : requestUri;
        }

        String apiKeyHeader() {
            return apiKeyHeader == null ? "" : apiKeyHeader;
        }

        private void register(String path, int status, String body, long delayMillis) {
            server.createContext(path, exchange -> handle(exchange, status, body, delayMillis));
        }

        private void handle(HttpExchange exchange, int status, String body, long delayMillis) throws IOException {
            requestUri = exchange.getRequestURI().toString();
            apiKeyHeader = exchange.getRequestHeaders().getFirst("X-QW-Api-Key");
            if (delayMillis > 0) {
                try {
                    Thread.sleep(delayMillis);
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted", interruptedException);
                }
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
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
