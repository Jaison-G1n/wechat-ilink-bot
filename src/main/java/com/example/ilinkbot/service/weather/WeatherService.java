package com.example.ilinkbot.service.weather;

import com.example.ilinkbot.client.weather.QWeatherClient;
import com.example.ilinkbot.config.WeatherProperties;
import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 校验 get_weather 参数和日期范围，再调用和风天气客户端。 */
@Service
public class WeatherService {

    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");
    private static final int MAX_FORECAST_DAYS = 30;

    private final QWeatherClient client;
    private final WeatherProperties properties;
    private final Clock clock;

    @Autowired
    public WeatherService(QWeatherClient client, WeatherProperties properties) {
        this(client, properties, Clock.system(CHINA_ZONE));
    }

    WeatherService(QWeatherClient client, WeatherProperties properties, Clock clock) {
        this.client = client;
        this.properties = properties;
        this.clock = clock;
    }

    public WeatherResult query(WeatherRequest request) {
        if (request == null || !StringUtils.hasText(request.location())) {
            return WeatherResult.failure("INVALID_LOCATION", "location is required");
        }
        String configurationError = properties.validationError();
        if (StringUtils.hasText(configurationError)) {
            return WeatherResult.failure("WEATHER_CONFIGURATION_ERROR", configurationError);
        }

        LocalDate today = LocalDate.now(clock);
        LocalDate requestedDate;
        try {
            requestedDate = StringUtils.hasText(request.date()) ? LocalDate.parse(request.date().trim()) : today;
        } catch (DateTimeParseException exception) {
            return WeatherResult.failure("INVALID_DATE", "date must use YYYY-MM-DD format");
        }
        LocalDate lastSupportedDate = today.plusDays(MAX_FORECAST_DAYS);
        if (requestedDate.isBefore(today) || requestedDate.isAfter(lastSupportedDate)) {
            return WeatherResult.failure(
                    "DATE_OUT_OF_RANGE",
                    "date must be between " + today + " and " + lastSupportedDate
            );
        }
        return client.query(request.location().trim(), requestedDate, today);
    }
}
