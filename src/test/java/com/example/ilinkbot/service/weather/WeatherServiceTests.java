package com.example.ilinkbot.service.weather;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.client.QWeatherGateway;
import com.example.ilinkbot.config.QWeatherProperties;
import com.example.ilinkbot.model.weather.CurrentWeather;
import com.example.ilinkbot.model.weather.DailyWeather;
import com.example.ilinkbot.model.weather.QWeatherLocation;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeatherServiceTests {

    private static final Clock FIXED_CLOCK = Clock.fixed(
            Instant.parse("2026-07-22T02:00:00Z"), ZoneId.of("Asia/Shanghai"));

    @Test
    void resolvesLocationBeforeQueryingCurrentWeather() {
        QWeatherGateway gateway = mock(QWeatherGateway.class);
        QWeatherLocation location = location();
        CurrentWeather weather = new CurrentWeather("2026-07-22T10:00+08:00", "小雨", "29", "31", "82", "东风", "3", "0.6");
        when(gateway.lookupLocation("杭州")).thenReturn(location);
        when(gateway.getCurrentWeather("101210101")).thenReturn(weather);

        var result = service(gateway).getCurrentWeather(" 杭州 ");

        assertThat(result.success()).isTrue();
        assertThat(result.city()).isEqualTo("杭州");
        assertThat(result.weather()).isEqualTo("小雨");
        verify(gateway).lookupLocation("杭州");
        verify(gateway).getCurrentWeather("101210101");
    }

    @Test
    void queriesSupportedFutureForecast() {
        QWeatherGateway gateway = mock(QWeatherGateway.class);
        when(gateway.lookupLocation("杭州")).thenReturn(location());
        when(gateway.getDailyForecast("101210101", 7)).thenReturn(List.of(day("2026-07-23")));

        var result = service(gateway).getForecast("杭州", 7);

        assertThat(result.success()).isTrue();
        assertThat(result.queryType()).isEqualTo("未来天气");
        assertThat(result.days()).extracting(DailyWeather::date).containsExactly("2026-07-23");
    }

    @Test
    void resolvesYesterdayForHistoricalWeather() {
        QWeatherGateway gateway = mock(QWeatherGateway.class);
        when(gateway.lookupLocation("杭州")).thenReturn(location());
        when(gateway.getHistoricalWeather("101210101", LocalDate.of(2026, 7, 21)))
                .thenReturn(day("2026-07-21"));

        var result = service(gateway).getHistoricalWeather("杭州", "昨天");

        assertThat(result.success()).isTrue();
        verify(gateway).getHistoricalWeather("101210101", LocalDate.of(2026, 7, 21));
    }

    @Test
    void rejectsHistoricalDateOutsideLastTenDays() {
        QWeatherGateway gateway = mock(QWeatherGateway.class);

        var result = service(gateway).getHistoricalWeather("杭州", "2026-07-11");

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("最近 10 天");
        verify(gateway, never()).lookupLocation("杭州");
    }

    @Test
    void reportsMissingConfigurationWithoutCallingProvider() {
        QWeatherGateway gateway = mock(QWeatherGateway.class);
        QWeatherProperties properties = new QWeatherProperties();

        var result = new WeatherService(gateway, properties).getCurrentWeather("杭州");

        assertThat(result.success()).isFalse();
        assertThat(result.message()).contains("未启用");
    }

    private WeatherService service(QWeatherGateway gateway) {
        return new WeatherService(gateway, enabledProperties(), FIXED_CLOCK);
    }

    private QWeatherLocation location() {
        return new QWeatherLocation("101210101", "杭州", "浙江", "中国");
    }

    private DailyWeather day(String date) {
        return new DailyWeather(date, "多云", "小雨", "25", "32", "75", "1.2", "东风", "3");
    }

    private QWeatherProperties enabledProperties() {
        QWeatherProperties properties = new QWeatherProperties();
        properties.setEnabled(true);
        properties.setApiHost("https://example.qweatherapi.com");
        properties.setApiKey("test-key");
        return properties;
    }
}
