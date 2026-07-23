package com.example.ilinkbot.client;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.QWeatherProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class QWeatherHttpClientTests {

    @Test
    void parsesCurrentForecastAndHistoricalWeatherResponses() throws Exception {
        try (WeatherServer server = WeatherServer.start()) {
            QWeatherHttpClient client = new QWeatherHttpClient(properties(server), new ObjectMapper());

            var location = client.lookupLocation("杭州");
            var current = client.getCurrentWeather(location.locationId());
            var forecast = client.getDailyForecast(location.locationId(), 7);
            var historical = client.getHistoricalWeather(location.locationId(), LocalDate.of(2026, 7, 21));

            assertThat(location.locationId()).isEqualTo("101210101");
            assertThat(location.name()).isEqualTo("杭州");
            assertThat(current.weather()).isEqualTo("小雨");
            assertThat(forecast).hasSize(2);
            assertThat(forecast.getFirst().date()).isEqualTo("2026-07-23");
            assertThat(forecast.getFirst().weatherDay()).isEqualTo("多云");
            assertThat(historical.date()).isEqualTo("2026-07-21");
            assertThat(historical.weatherDay()).isEqualTo("晴、多云");
            assertThat(server.lastHistoricalQuery()).contains("date=20260721");
            assertThat(server.apiKeyHeader()).isEqualTo("test-key");
        }
    }

    private QWeatherProperties properties(WeatherServer server) {
        QWeatherProperties properties = new QWeatherProperties();
        properties.setEnabled(true);
        properties.setApiHost(server.baseUrl());
        properties.setApiKey("test-key");
        properties.setTimeout(Duration.ofSeconds(2));
        return properties;
    }

    private static final class WeatherServer implements AutoCloseable {

        private final HttpServer server;
        private volatile String apiKeyHeader;
        private volatile String lastHistoricalQuery;

        private WeatherServer(HttpServer server) {
            this.server = server;
        }

        static WeatherServer start() throws IOException {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            WeatherServer fixture = new WeatherServer(server);
            server.createContext("/geo/v2/city/lookup", exchange -> fixture.respond(exchange, """
                    {"code":"200","location":[{"id":"101210101","name":"杭州","adm1":"浙江","country":"中国"}]}
                    """));
            server.createContext("/v7/weather/now", exchange -> fixture.respond(exchange, """
                    {"code":"200","now":{"obsTime":"2026-07-22T10:00+08:00","text":"小雨","temp":"29","feelsLike":"31","humidity":"82","windDir":"东风","windScale":"3","precip":"0.6"}}
                    """));
            server.createContext("/v7/weather/7d", exchange -> fixture.respond(exchange, """
                    {"code":"200","daily":[
                      {"fxDate":"2026-07-23","textDay":"多云","textNight":"小雨","tempMin":"25","tempMax":"32","humidity":"75","precip":"1.2","windDirDay":"东风","windScaleDay":"3-4"},
                      {"fxDate":"2026-07-24","textDay":"晴","textNight":"晴","tempMin":"26","tempMax":"34","humidity":"68","precip":"0.0","windDirDay":"南风","windScaleDay":"2"}
                    ]}
                    """));
            server.createContext("/v7/historical/weather", exchange -> {
                fixture.lastHistoricalQuery = exchange.getRequestURI().getRawQuery();
                fixture.respond(exchange, """
                        {"code":"200","weatherDaily":{"date":"2026-07-21","tempMin":"24","tempMax":"33","humidity":"70","precip":"0.0","windDir":"东风","windScale":"2"},
                         "weatherHourly":[{"text":"晴"},{"text":"晴"},{"text":"多云"}]}
                        """);
            });
            server.start();
            return fixture;
        }

        String baseUrl() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String apiKeyHeader() {
            return apiKeyHeader;
        }

        String lastHistoricalQuery() {
            return lastHistoricalQuery;
        }

        private void respond(HttpExchange exchange, String json) throws IOException {
            apiKeyHeader = exchange.getRequestHeaders().getFirst("X-QW-Api-Key");
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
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
