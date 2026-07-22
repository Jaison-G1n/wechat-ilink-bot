package com.example.ilinkbot.service.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.weather.QWeatherClient;
import com.example.ilinkbot.config.WeatherProperties;
import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import org.junit.jupiter.api.Test;

class WeatherServiceTests {

    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-07-22T08:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test
    void forwardsValidTodayAndFutureRequests() {
        QWeatherClient client = mock(QWeatherClient.class);
        WeatherResult expected = WeatherResult.current(
                "南京", "江苏", "2026-07-22", "2026-07-22T16:00+08:00",
                "多云", "31", "34", "70", "东南风", "3", "0.0");
        when(client.query("南京", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22)))
                .thenReturn(expected);

        WeatherResult result = service(client).query(new WeatherRequest(" 南京 ", null));

        assertThat(result).isEqualTo(expected);
        verify(client).query("南京", LocalDate.of(2026, 7, 22), LocalDate.of(2026, 7, 22));
    }

    @Test
    void rejectsBlankLocationAndInvalidDateWithoutCallingClient() {
        QWeatherClient client = mock(QWeatherClient.class);

        WeatherResult blank = service(client).query(new WeatherRequest(" ", null));
        WeatherResult invalidDate = service(client).query(new WeatherRequest("南京", "明天"));

        assertThat(blank.errorCode()).isEqualTo("INVALID_LOCATION");
        assertThat(invalidDate.errorCode()).isEqualTo("INVALID_DATE");
        verify(client, never()).query(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void rejectsPastAndDatesBeyondThirtyDays() {
        QWeatherClient client = mock(QWeatherClient.class);

        WeatherResult past = service(client).query(new WeatherRequest("南京", "2026-07-21"));
        WeatherResult tooFar = service(client).query(new WeatherRequest("南京", "2026-08-22"));

        assertThat(past.errorCode()).isEqualTo("DATE_OUT_OF_RANGE");
        assertThat(tooFar.errorCode()).isEqualTo("DATE_OUT_OF_RANGE");
        assertThat(tooFar.errorMessage()).contains("2026-08-21");
    }

    @Test
    void returnsConfigurationFailureBeforeCallingClient() {
        QWeatherClient client = mock(QWeatherClient.class);
        WeatherProperties properties = new WeatherProperties();

        WeatherResult result = new WeatherService(client, properties, CLOCK)
                .query(new WeatherRequest("南京", null));

        assertThat(result.errorCode()).isEqualTo("WEATHER_CONFIGURATION_ERROR");
        verify(client, never()).query(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    private WeatherService service(QWeatherClient client) {
        WeatherProperties properties = new WeatherProperties();
        properties.setApiHost("https://example.qweatherapi.com");
        properties.setApiKey("test-key");
        return new WeatherService(client, properties, CLOCK);
    }
}
