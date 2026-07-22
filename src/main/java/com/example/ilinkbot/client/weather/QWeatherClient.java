package com.example.ilinkbot.client.weather;

import com.example.ilinkbot.config.WeatherProperties;
import java.net.URI;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriBuilder;
import reactor.core.publisher.Mono;

@Slf4j
@Component
@RequiredArgsConstructor
public class QWeatherClient {

    public static final String ERROR_WEATHER_API_TIMEOUT = "WEATHER_API_TIMEOUT";
    public static final String ERROR_WEATHER_API_ERROR = "WEATHER_API_ERROR";
    public static final String ERROR_INVALID_WEATHER_RESPONSE = "INVALID_WEATHER_RESPONSE";

    private static final String API_KEY_HEADER = "X-QW-Api-Key";
    private static final String SUCCESS_CODE = "200";

    private final WebClient.Builder webClientBuilder;
    private final WeatherProperties properties;

    public Optional<Place> lookupLocation(String location) {
        GeoResponse response = get(
                "location_lookup",
                uriBuilder -> uriBuilder
                        .path("/geo/v2/city/lookup")
                        .queryParam("location", location)
                        .build(),
                GeoResponse.class
        );
        ensureSuccessCode(response == null ? null : response.code());
        if (response.location() == null || response.location().isEmpty()) {
            return Optional.empty();
        }
        LocationItem item = response.location().getFirst();
        if (!StringUtils.hasText(item.id()) || !StringUtils.hasText(item.name()) || !StringUtils.hasText(item.tz())) {
            throw new IllegalStateException(ERROR_INVALID_WEATHER_RESPONSE);
        }
        return Optional.of(new Place(item.id(), item.name(), item.tz()));
    }

    public Now fetchNow(String locationId) {
        NowResponse response = get(
                "current_weather",
                uriBuilder -> uriBuilder
                        .path("/v7/weather/now")
                        .queryParam("location", locationId)
                        .build(),
                NowResponse.class
        );
        ensureSuccessCode(response == null ? null : response.code());
        if (response.now() == null) {
            throw new IllegalStateException(ERROR_INVALID_WEATHER_RESPONSE);
        }
        NowData now = response.now();
        return new Now(now.text(), now.temp(), now.feelsLike(), now.humidity(), now.windSpeed());
    }

    public List<Daily> fetch7DayForecast(String locationId) {
        DailyResponse response = get(
                "seven_day_forecast",
                uriBuilder -> uriBuilder
                        .path("/v7/weather/7d")
                        .queryParam("location", locationId)
                        .build(),
                DailyResponse.class
        );
        ensureSuccessCode(response == null ? null : response.code());
        if (response.daily() == null || response.daily().isEmpty()) {
            throw new IllegalStateException(ERROR_INVALID_WEATHER_RESPONSE);
        }
        return response.daily().stream()
                .map(item -> new Daily(
                        item.fxDate(),
                        item.textDay(),
                        item.tempMin(),
                        item.tempMax(),
                        item.humidity(),
                        item.pop(),
                        item.windSpeedDay()
                ))
                .toList();
    }

    private <T> T get(String operation, Function<UriBuilder, URI> uriFunction, Class<T> responseType) {
        ensureConfigured();
        long startedAt = System.nanoTime();
        log.info("QWeather request started operation={}", operation);
        try {
            T body = webClientBuilder
                    .baseUrl(normalizedApiHost())
                    .build()
                    .get()
                    .uri(uriFunction)
                    .header(API_KEY_HEADER, properties.getApiKey())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .onStatus(status -> status.isError(), this::httpStatusFailure)
                    .bodyToMono(responseType)
                    .timeout(properties.getTimeout())
                    .block();
            if (body == null) {
                throw new IllegalStateException(ERROR_INVALID_WEATHER_RESPONSE);
            }
            log.info("QWeather request completed operation={} elapsedMs={}", operation, elapsedMillis(startedAt));
            return body;
        } catch (RuntimeException exception) {
            String errorCode;
            if (hasCause(exception, TimeoutException.class)) {
                errorCode = ERROR_WEATHER_API_TIMEOUT;
            } else if (exception instanceof IllegalStateException stateException && isKnownError(stateException.getMessage())) {
                errorCode = stateException.getMessage();
            } else {
                errorCode = ERROR_WEATHER_API_ERROR;
            }
            log.warn(
                    "QWeather request failed operation={} errorCode={} exceptionType={} elapsedMs={}",
                    operation,
                    errorCode,
                    exception.getClass().getSimpleName(),
                    elapsedMillis(startedAt)
            );
            log.debug("QWeather request failure detail operation={}", operation, exception);
            if (exception instanceof IllegalStateException stateException && errorCode.equals(stateException.getMessage())) {
                throw stateException;
            }
            throw new IllegalStateException(errorCode, exception);
        }
    }

    private Mono<? extends Throwable> httpStatusFailure(ClientResponse response) {
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(ignored -> new IllegalStateException(ERROR_WEATHER_API_ERROR));
    }

    private void ensureSuccessCode(String code) {
        if (!SUCCESS_CODE.equals(code)) {
            throw new IllegalStateException(ERROR_WEATHER_API_ERROR);
        }
    }

    private void ensureConfigured() {
        if (!StringUtils.hasText(properties.getApiHost()) || !StringUtils.hasText(properties.getApiKey())) {
            throw new IllegalStateException(ERROR_WEATHER_API_ERROR);
        }
    }

    private String normalizedApiHost() {
        String host = properties.getApiHost().trim();
        while (host.endsWith("/")) {
            host = host.substring(0, host.length() - 1);
        }
        return host;
    }

    private boolean isKnownError(String message) {
        return ERROR_WEATHER_API_TIMEOUT.equals(message)
                || ERROR_WEATHER_API_ERROR.equals(message)
                || ERROR_INVALID_WEATHER_RESPONSE.equals(message);
    }

    private boolean hasCause(Throwable throwable, Class<? extends Throwable> targetType) {
        Throwable current = throwable;
        while (current != null) {
            if (targetType.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private long elapsedMillis(long startedAt) {
        return java.time.Duration.ofNanos(System.nanoTime() - startedAt).toMillis();
    }

    public record Place(String id, String name, String timezone) {
    }

    public record Now(String weather, String temperature, String feelsLike, String humidity, String windSpeed) {
    }

    public record Daily(
            String fxDate,
            String weather,
            String minimumTemperature,
            String maximumTemperature,
            String humidity,
            String precipitationProbability,
            String windSpeed
    ) {
    }

    private record GeoResponse(String code, List<LocationItem> location) {
    }

    private record LocationItem(String id, String name, String tz) {
    }

    private record NowResponse(String code, NowData now) {
    }

    private record NowData(String text, String temp, String feelsLike, String humidity, String windSpeed) {
    }

    private record DailyResponse(String code, List<DailyItem> daily) {
    }

    private record DailyItem(
            String fxDate,
            String textDay,
            String tempMin,
            String tempMax,
            String humidity,
            String pop,
            String windSpeedDay
    ) {
    }
}
