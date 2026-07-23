package com.example.ilinkbot.client.weather;

import com.example.ilinkbot.config.WeatherProperties;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 使用 X-QW-Api-Key 请求头调用和风天气 GeoAPI 及天气接口。 */
@Slf4j
@Component
public class QWeatherClient {

    private final WeatherProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public QWeatherClient(WeatherProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(properties.getTimeout())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** 解析地点后查询今天实时天气或未来逐日预报。 */
    public WeatherResult query(String location, LocalDate requestedDate, LocalDate today) {
        try {
            JsonNode locationRoot = getJson(
                    "/geo/v2/city/lookup?location=" + encode(location) + "&number=1&lang=zh",
                    "location_lookup"
            );
            if (!businessSuccess(locationRoot)) {
                return businessFailure(locationRoot);
            }
            JsonNode locations = locationRoot.path("location");
            if (!locations.isArray() || locations.isEmpty()) {
                return WeatherResult.failure("LOCATION_NOT_FOUND", "weather location was not found");
            }
            JsonNode selected = locations.get(0);
            String locationId = selected.path("id").asText("");
            if (!StringUtils.hasText(locationId)) {
                return WeatherResult.failure("WEATHER_RESPONSE_INVALID", "weather location response is invalid");
            }
            String resolvedName = selected.path("name").asText(location);
            String administrativeArea = selected.path("adm1").asText("");
            return requestedDate.equals(today)
                    ? currentWeather(locationId, resolvedName, administrativeArea, requestedDate)
                    : forecastWeather(locationId, resolvedName, administrativeArea, requestedDate);
        } catch (WeatherClientFailure failure) {
            return WeatherResult.failure(failure.errorCode, failure.safeMessage);
        } catch (RuntimeException exception) {
            log.warn("QWeather request failed operation=query exceptionType={}", exception.getClass().getSimpleName());
            log.debug("QWeather request failure detail", exception);
            return WeatherResult.failure("WEATHER_API_ERROR", "weather service request failed");
        }
    }

    private WeatherResult currentWeather(
            String locationId,
            String location,
            String administrativeArea,
            LocalDate date
    ) {
        JsonNode root = getJson(
                "/v7/weather/now?location=" + encode(locationId) + "&lang=zh&unit=m",
                "current_weather"
        );
        if (!businessSuccess(root)) {
            return businessFailure(root);
        }
        JsonNode now = root.path("now");
        if (!now.isObject() || now.isEmpty()) {
            return WeatherResult.failure("WEATHER_RESPONSE_INVALID", "current weather response is invalid");
        }
        return WeatherResult.current(
                location, administrativeArea, date.toString(), now.path("obsTime").asText(""),
                now.path("text").asText(""), now.path("temp").asText(""),
                now.path("feelsLike").asText(""), now.path("humidity").asText(""),
                now.path("windDir").asText(""), now.path("windScale").asText(""),
                now.path("precip").asText("")
        );
    }

    private WeatherResult forecastWeather(
            String locationId,
            String location,
            String administrativeArea,
            LocalDate requestedDate
    ) {
        JsonNode root = getJson(
                "/v7/weather/30d?location=" + encode(locationId) + "&lang=zh&unit=m",
                "daily_forecast"
        );
        if (!businessSuccess(root)) {
            return businessFailure(root);
        }
        Optional<JsonNode> matchingDay = findForecastDay(root.path("daily"), requestedDate);
        if (matchingDay.isEmpty()) {
            return WeatherResult.failure("DATE_OUT_OF_RANGE", "requested forecast date is unavailable");
        }
        JsonNode day = matchingDay.get();
        return WeatherResult.forecast(
                location, administrativeArea, requestedDate.toString(),
                weatherText(day.path("textDay").asText(""), day.path("textNight").asText("")),
                day.path("tempMin").asText(""), day.path("tempMax").asText(""),
                day.path("humidity").asText(""), day.path("windDirDay").asText(""),
                day.path("windScaleDay").asText(""), day.path("precip").asText("")
        );
    }

    private Optional<JsonNode> findForecastDay(JsonNode daily, LocalDate requestedDate) {
        if (!daily.isArray()) {
            return Optional.empty();
        }
        for (JsonNode day : daily) {
            if (requestedDate.toString().equals(day.path("fxDate").asText())) {
                return Optional.of(day);
            }
        }
        return Optional.empty();
    }

    private JsonNode getJson(String pathAndQuery, String operation) {
        HttpRequest request;
        try {
            request = HttpRequest.newBuilder()
                    .uri(URI.create(properties.normalizedApiHost() + pathAndQuery))
                    .timeout(properties.getTimeout())
                    .header("Accept", "application/json")
                    .header("Accept-Encoding", "gzip, identity")
                    .header("X-QW-Api-Key", properties.getApiKey())
                    .GET()
                    .build();
        } catch (IllegalArgumentException exception) {
            throw new WeatherClientFailure("WEATHER_CONFIGURATION_ERROR", "QWeather API host is invalid");
        }

        long startedAt = System.nanoTime();
        try {
            log.info("QWeather request started operation={}", operation);
            HttpResponse<byte[]> response = httpClient.send(
                    request,
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            log.info("QWeather request completed operation={} status={} elapsedMs={}",
                    operation, response.statusCode(), elapsedMillis(startedAt));
            if (response.statusCode() == 429) {
                throw new WeatherClientFailure("WEATHER_RATE_LIMITED", "weather service rate limit exceeded");
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new WeatherClientFailure("WEATHER_API_ERROR", "weather service returned an HTTP error");
            }
            JsonNode root = objectMapper.readTree(decodeBody(response));
            String businessCode = root.path("code").asText("");
            if (StringUtils.hasText(businessCode) && !"200".equals(businessCode)) {
                log.warn("QWeather request returned API error operation={} code={}", operation, businessCode);
            }
            return root;
        } catch (HttpTimeoutException exception) {
            throw new WeatherClientFailure("WEATHER_TIMEOUT", "weather service request timed out");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new WeatherClientFailure("WEATHER_API_ERROR", "weather service request was interrupted");
        } catch (IOException exception) {
            throw new WeatherClientFailure("WEATHER_API_ERROR", "weather service request failed");
        }
    }

    private String decodeBody(HttpResponse<byte[]> response) throws IOException {
        byte[] body = response.body();
        if (isGzipEncoded(response) || isGzip(body)) {
            try (GZIPInputStream gzipInputStream = new GZIPInputStream(new ByteArrayInputStream(body))) {
                return new String(gzipInputStream.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    private boolean isGzipEncoded(HttpResponse<?> response) {
        return response.headers().firstValue("content-encoding")
                .map(value -> value.toLowerCase(Locale.ROOT).contains("gzip"))
                .orElse(false);
    }

    private boolean isGzip(byte[] body) {
        return body.length >= 2 && (body[0] & 0xff) == 0x1f && (body[1] & 0xff) == 0x8b;
    }

    private boolean businessSuccess(JsonNode root) {
        return "200".equals(root.path("code").asText());
    }

    private WeatherResult businessFailure(JsonNode root) {
        String code = root.path("code").asText("");
        if ("429".equals(code)) {
            return WeatherResult.failure("WEATHER_RATE_LIMITED", "weather service rate limit exceeded");
        }
        if ("404".equals(code)) {
            return WeatherResult.failure("LOCATION_NOT_FOUND", "weather location was not found");
        }
        return WeatherResult.failure("WEATHER_API_ERROR", "weather service returned an API error");
    }

    private String weatherText(String day, String night) {
        if (!StringUtils.hasText(day)) {
            return night;
        }
        if (!StringUtils.hasText(night) || day.equals(night)) {
            return day;
        }
        return day + "转" + night;
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    private static final class WeatherClientFailure extends RuntimeException {
        private final String errorCode;
        private final String safeMessage;

        private WeatherClientFailure(String errorCode, String safeMessage) {
            super(safeMessage);
            this.errorCode = errorCode;
            this.safeMessage = safeMessage;
        }
    }
}
