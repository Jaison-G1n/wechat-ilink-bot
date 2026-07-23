package com.example.ilinkbot.client;

import com.example.ilinkbot.model.weather.CurrentWeather;
import com.example.ilinkbot.model.weather.DailyWeather;
import com.example.ilinkbot.model.weather.QWeatherLocation;
import java.time.LocalDate;
import java.util.List;

/** 隔离和风天气 HTTP 实现，便于测试和后续切换认证方式。 */
public interface QWeatherGateway {

    /** 将城市名称解析为和风天气 LocationID。 */
    QWeatherLocation lookupLocation(String city);

    /** 查询指定位置的实时天气。 */
    CurrentWeather getCurrentWeather(String locationId);

    /** 查询指定位置未来若干天的逐日预报。 */
    List<DailyWeather> getDailyForecast(String locationId, int days);

    /** 查询指定位置某个历史日期的天气。 */
    DailyWeather getHistoricalWeather(String locationId, LocalDate date);
}
