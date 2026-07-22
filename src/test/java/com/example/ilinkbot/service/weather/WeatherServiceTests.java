package com.example.ilinkbot.service.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.weather.QWeatherClient;
import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WeatherServiceTests {

    private final Clock clock = Clock.fixed(Instant.parse("2026-07-22T00:00:00Z"), ZoneOffset.UTC);

    @Test
    void blankLocationReturnsInvalidLocation() {
        QWeatherClient client = mockClient();
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest(" ", null));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(WeatherService.INVALID_LOCATION);
        verify(client, never()).lookupLocation(anyString());
    }

    @Test
    void badDateReturnsInvalidDate() {
        QWeatherClient client = mockClient();
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", "2026-13-01"));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(WeatherService.INVALID_DATE);
        verify(client, never()).lookupLocation(anyString());
    }

    @Test
    void missingLocationReturnsNotFound() {
        QWeatherClient client = mockClient();
        when(client.lookupLocation("南京")).thenReturn(Optional.empty());
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", null));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(WeatherService.LOCATION_NOT_FOUND);
    }

    @Test
    void todayQueryUsesNowAndMergesDailyForecast() {
        QWeatherClient client = mockClient();
        when(client.lookupLocation("南京")).thenReturn(Optional.of(place()));
        when(client.fetchNow("101010100")).thenReturn(new QWeatherClient.Now("多云", "28", "30", "61", "2.5"));
        when(client.fetch7DayForecast("101010100")).thenReturn(List.of(
                daily("2026-07-22", "晴", "26", "32", "60", "10", "2.2"),
                daily("2026-07-23", "阵雨", "25", "31", "62", "35", "3.1")
        ));
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", null));

        assertThat(result.success()).isTrue();
        assertThat(result.location()).isEqualTo("南京");
        assertThat(result.date()).isEqualTo("2026-07-22");
        assertThat(result.weather()).isEqualTo("多云");
        assertThat(result.temperature()).isEqualTo(28.0);
        assertThat(result.feelsLike()).isEqualTo(30.0);
        assertThat(result.minimumTemperature()).isEqualTo(26.0);
        assertThat(result.maximumTemperature()).isEqualTo(32.0);
        assertThat(result.humidity()).isEqualTo(61);
        assertThat(result.precipitationProbability()).isEqualTo(10);
        assertThat(result.windSpeed()).isEqualTo(2.5);
        verify(client).fetchNow("101010100");
    }

    @Test
    void tomorrowQueryUsesSevenDayForecastAndMatchesFxDate() {
        QWeatherClient client = mockClient();
        when(client.lookupLocation("南京")).thenReturn(Optional.of(place()));
        when(client.fetch7DayForecast("101010100")).thenReturn(List.of(
                daily("2026-07-22", "晴", "26", "32", "60", "10", "2.2"),
                daily("2026-07-23", "阵雨", "25", "31", "62", "35", "3.1")
        ));
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", "2026-07-23"));

        assertThat(result.success()).isTrue();
        assertThat(result.date()).isEqualTo("2026-07-23");
        assertThat(result.weather()).isEqualTo("阵雨");
        assertThat(result.minimumTemperature()).isEqualTo(25.0);
        assertThat(result.maximumTemperature()).isEqualTo(31.0);
        verify(client, never()).fetchNow(anyString());
    }

    @Test
    void dayAfterTomorrowDoesNotChooseFirstDailyRow() {
        QWeatherClient client = mockClient();
        when(client.lookupLocation("南京")).thenReturn(Optional.of(place()));
        when(client.fetch7DayForecast("101010100")).thenReturn(List.of(
                daily("2026-07-23", "阵雨", "25", "31", "62", "35", "3.1"),
                daily("2026-07-24", "雷阵雨", "24", "30", "67", "50", "4.2")
        ));
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", "2026-07-24"));

        assertThat(result.success()).isTrue();
        assertThat(result.date()).isEqualTo("2026-07-24");
        assertThat(result.weather()).isEqualTo("雷阵雨");
    }

    @Test
    void pastDateReturnsOutOfRange() {
        QWeatherClient client = mockClient();
        when(client.lookupLocation("南京")).thenReturn(Optional.of(place()));
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", "2026-07-21"));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(WeatherService.DATE_OUT_OF_RANGE);
    }

    @Test
    void timeoutErrorMapsToWeatherApiTimeout() {
        QWeatherClient client = mockClient();
        when(client.lookupLocation("南京")).thenThrow(new IllegalStateException(QWeatherClient.ERROR_WEATHER_API_TIMEOUT));
        WeatherService service = new WeatherService(client, clock);

        WeatherResult result = service.query(new WeatherRequest("南京", null));

        assertThat(result.success()).isFalse();
        assertThat(result.errorCode()).isEqualTo(WeatherService.WEATHER_API_TIMEOUT);
    }

    private QWeatherClient mockClient() {
        return org.mockito.Mockito.mock(QWeatherClient.class);
    }

    private QWeatherClient.Place place() {
        return new QWeatherClient.Place("101010100", "南京", "Asia/Shanghai");
    }

    private QWeatherClient.Daily daily(String date, String weather, String min, String max, String humidity, String pop, String windSpeed) {
        return new QWeatherClient.Daily(date, weather, min, max, humidity, pop, windSpeed);
    }
}
