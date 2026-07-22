package com.example.ilinkbot.service.weather;

import com.example.ilinkbot.client.weather.QWeatherClient;
import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class WeatherService {

    public static final String INVALID_LOCATION = "INVALID_LOCATION";
    public static final String INVALID_DATE = "INVALID_DATE";
    public static final String DATE_OUT_OF_RANGE = "DATE_OUT_OF_RANGE";
    public static final String LOCATION_NOT_FOUND = "LOCATION_NOT_FOUND";
    public static final String WEATHER_API_TIMEOUT = "WEATHER_API_TIMEOUT";
    public static final String WEATHER_API_ERROR = "WEATHER_API_ERROR";
    public static final String INVALID_WEATHER_RESPONSE = "INVALID_WEATHER_RESPONSE";

    private final QWeatherClient qWeatherClient;
    private final Clock clock;

    @Autowired
    public WeatherService(QWeatherClient qWeatherClient) {
        this(qWeatherClient, Clock.systemUTC());
    }

    WeatherService(QWeatherClient qWeatherClient, Clock clock) {
        this.qWeatherClient = qWeatherClient;
        this.clock = clock;
    }

    public WeatherResult query(WeatherRequest request) {
        String location = request == null ? "" : normalize(request.location());
        if (!StringUtils.hasText(location)) {
            return WeatherResult.failure(INVALID_LOCATION, "location is required");
        }

        LocalDate requestedDate = null;
        String rawDate = request == null ? "" : normalize(request.date());
        if (StringUtils.hasText(rawDate)) {
            try {
                requestedDate = LocalDate.parse(rawDate);
            } catch (DateTimeException exception) {
                return WeatherResult.failure(location, rawDate, INVALID_DATE, "date must be YYYY-MM-DD");
            }
        }

        try {
            Optional<QWeatherClient.Place> place = qWeatherClient.lookupLocation(location);
            if (place.isEmpty()) {
                return WeatherResult.failure(location, rawDateOrNull(rawDate), LOCATION_NOT_FOUND, "location was not found");
            }

            LocalDate localToday = localToday(place.get().timezone());
            LocalDate targetDate = requestedDate == null ? localToday : requestedDate;
            if (targetDate.isBefore(localToday) || targetDate.isAfter(localToday.plusDays(6))) {
                return WeatherResult.failure(place.get().name(), targetDate.toString(), DATE_OUT_OF_RANGE, "date must be today or within 7 days");
            }

            if (targetDate.equals(localToday)) {
                return queryToday(place.get(), targetDate);
            }
            return queryForecast(place.get(), targetDate);
        } catch (RuntimeException exception) {
            return WeatherResult.failure(location, rawDateOrNull(rawDate), mapErrorCode(exception), mapErrorMessage(exception));
        }
    }

    private WeatherResult queryToday(QWeatherClient.Place place, LocalDate targetDate) {
        QWeatherClient.Now now = qWeatherClient.fetchNow(place.id());
        QWeatherClient.Daily daily = findDaily(qWeatherClient.fetch7DayForecast(place.id()), targetDate).orElse(null);
        return WeatherResult.success(
                place.name(),
                targetDate.toString(),
                now.weather(),
                toDouble(now.temperature()),
                toDouble(now.feelsLike()),
                daily == null ? null : toDouble(daily.minimumTemperature()),
                daily == null ? null : toDouble(daily.maximumTemperature()),
                toInteger(now.humidity()),
                daily == null ? null : toInteger(daily.precipitationProbability()),
                toDouble(now.windSpeed())
        );
    }

    private WeatherResult queryForecast(QWeatherClient.Place place, LocalDate targetDate) {
        List<QWeatherClient.Daily> dailyItems = qWeatherClient.fetch7DayForecast(place.id());
        QWeatherClient.Daily daily = findDaily(dailyItems, targetDate)
                .orElseThrow(() -> new IllegalStateException(INVALID_WEATHER_RESPONSE));
        return WeatherResult.success(
                place.name(),
                targetDate.toString(),
                daily.weather(),
                null,
                null,
                toDouble(daily.minimumTemperature()),
                toDouble(daily.maximumTemperature()),
                toInteger(daily.humidity()),
                toInteger(daily.precipitationProbability()),
                toDouble(daily.windSpeed())
        );
    }

    private Optional<QWeatherClient.Daily> findDaily(List<QWeatherClient.Daily> dailyItems, LocalDate targetDate) {
        if (dailyItems == null || dailyItems.isEmpty()) {
            return Optional.empty();
        }
        String date = targetDate.toString();
        return dailyItems.stream()
                .filter(item -> date.equals(item.fxDate()))
                .findFirst();
    }

    private LocalDate localToday(String timezone) {
        try {
            return LocalDate.now(clock.withZone(ZoneId.of(timezone)));
        } catch (DateTimeException exception) {
            throw new IllegalStateException(INVALID_WEATHER_RESPONSE, exception);
        }
    }

    private String mapErrorCode(RuntimeException exception) {
        if (hasCauseMessage(exception, QWeatherClient.ERROR_WEATHER_API_TIMEOUT) || hasCauseMessage(exception, WEATHER_API_TIMEOUT)) {
            return WEATHER_API_TIMEOUT;
        }
        if (hasCauseMessage(exception, QWeatherClient.ERROR_INVALID_WEATHER_RESPONSE) || hasCauseMessage(exception, INVALID_WEATHER_RESPONSE)) {
            return INVALID_WEATHER_RESPONSE;
        }
        return WEATHER_API_ERROR;
    }

    private String mapErrorMessage(RuntimeException exception) {
        return switch (mapErrorCode(exception)) {
            case WEATHER_API_TIMEOUT -> "weather api request timed out";
            case INVALID_WEATHER_RESPONSE -> "weather api response was invalid";
            default -> "weather api request failed";
        };
    }

    private boolean hasCauseMessage(Throwable throwable, String message) {
        Throwable current = throwable;
        while (current != null) {
            if (message.equals(current.getMessage())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private Double toDouble(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Double.valueOf(value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalStateException(INVALID_WEATHER_RESPONSE, exception);
        }
    }

    private Integer toInteger(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalStateException(INVALID_WEATHER_RESPONSE, exception);
        }
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private String rawDateOrNull(String rawDate) {
        return StringUtils.hasText(rawDate) ? rawDate : null;
    }
}
