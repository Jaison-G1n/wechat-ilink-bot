package com.example.ilinkbot.service.weather;

import com.example.ilinkbot.client.QWeatherGateway;
import com.example.ilinkbot.config.QWeatherProperties;
import com.example.ilinkbot.exception.QWeatherException;
import com.example.ilinkbot.model.weather.CurrentWeather;
import com.example.ilinkbot.model.weather.DailyWeather;
import com.example.ilinkbot.model.weather.DailyWeatherToolResult;
import com.example.ilinkbot.model.weather.QWeatherLocation;
import com.example.ilinkbot.model.weather.WeatherToolResult;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 编排城市搜索以及实时、未来和历史天气查询。 */
@Slf4j
@Service
public class WeatherService {

    private static final Set<Integer> SUPPORTED_FORECAST_DAYS = Set.of(3, 7, 10, 15, 30);
    private static final ZoneId CHINA_ZONE = ZoneId.of("Asia/Shanghai");

    private final QWeatherGateway qWeatherGateway;
    private final QWeatherProperties properties;
    private final Clock clock;

    /** 生产环境使用中国时区判断历史天气的可查询日期。 */
    @Autowired
    public WeatherService(QWeatherGateway qWeatherGateway, QWeatherProperties properties) {
        this(qWeatherGateway, properties, Clock.system(CHINA_ZONE));
    }

    /** 允许测试注入固定时间，避免“昨天”等相对日期产生不稳定测试。 */
    WeatherService(QWeatherGateway qWeatherGateway, QWeatherProperties properties, Clock clock) {
        this.qWeatherGateway = qWeatherGateway;
        this.properties = properties;
        this.clock = clock;
    }

    /** 查询指定城市当前天气。 */
    public WeatherToolResult getCurrentWeather(String city) {
        String error = validateCommon(city);
        if (StringUtils.hasText(error)) {
            return WeatherToolResult.failure(error);
        }
        try {
            QWeatherLocation location = qWeatherGateway.lookupLocation(city.trim());
            CurrentWeather weather = qWeatherGateway.getCurrentWeather(location.locationId());
            return WeatherToolResult.success(location, weather);
        } catch (QWeatherException e) {
            logFailure("实时天气", city, e);
            return WeatherToolResult.failure(e.getMessage());
        }
    }

    /** 查询指定城市未来 3、7、10、15 或 30 天的逐日预报。 */
    public DailyWeatherToolResult getForecast(String city, int days) {
        String queryType = "未来天气";
        String error = validateCommon(city);
        if (StringUtils.hasText(error)) {
            return DailyWeatherToolResult.failure(queryType, error);
        }
        if (!SUPPORTED_FORECAST_DAYS.contains(days)) {
            return DailyWeatherToolResult.failure(queryType, "仅支持查询未来 3、7、10、15 或 30 天的天气预报");
        }
        try {
            QWeatherLocation location = qWeatherGateway.lookupLocation(city.trim());
            List<DailyWeather> forecast = qWeatherGateway.getDailyForecast(location.locationId(), days);
            return DailyWeatherToolResult.success(location, queryType, forecast);
        } catch (QWeatherException e) {
            logFailure(queryType, city, e);
            return DailyWeatherToolResult.failure(queryType, e.getMessage());
        }
    }

    /** 查询昨天、前天或明确日期对应的历史天气。 */
    public DailyWeatherToolResult getHistoricalWeather(String city, String dateExpression) {
        String queryType = "历史天气";
        String error = validateCommon(city);
        if (StringUtils.hasText(error)) {
            return DailyWeatherToolResult.failure(queryType, error);
        }
        LocalDate date;
        try {
            date = parseHistoricalDate(dateExpression);
        } catch (IllegalArgumentException e) {
            return DailyWeatherToolResult.failure(queryType, e.getMessage());
        }
        try {
            QWeatherLocation location = qWeatherGateway.lookupLocation(city.trim());
            DailyWeather weather = qWeatherGateway.getHistoricalWeather(location.locationId(), date);
            return DailyWeatherToolResult.success(location, queryType, List.of(weather));
        } catch (QWeatherException e) {
            logFailure(queryType, city, e);
            return DailyWeatherToolResult.failure(queryType, e.getMessage());
        }
    }

    /** 解析相对日期或 yyyy-MM-dd，并校验最近十天且不含今天的限制。 */
    private LocalDate parseHistoricalDate(String expression) {
        if (!StringUtils.hasText(expression)) {
            throw new IllegalArgumentException("请提供历史日期，例如昨天、前天或 2026-07-21");
        }
        LocalDate today = LocalDate.now(clock);
        String normalized = expression.trim();
        LocalDate date;
        try {
            date = switch (normalized) {
                case "昨天" -> today.minusDays(1);
                case "前天" -> today.minusDays(2);
                default -> LocalDate.parse(normalized);
            };
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("历史日期格式不正确，请使用昨天、前天或 yyyy-MM-dd");
        }
        LocalDate earliest = today.minusDays(10);
        LocalDate latest = today.minusDays(1);
        if (date.isBefore(earliest) || date.isAfter(latest)) {
            throw new IllegalArgumentException("历史天气仅支持查询 " + earliest + " 至 " + latest + "（最近 10 天，不含今天）");
        }
        return date;
    }

    /** 校验所有天气查询共用的城市和配置项。 */
    private String validateCommon(String city) {
        if (!StringUtils.hasText(city)) {
            return "请提供需要查询的城市名称";
        }
        return properties.validationError();
    }

    /** 使用统一中文格式记录天气工具失败原因。 */
    private void logFailure(String queryType, String city, QWeatherException error) {
        log.warn("流程=天气工具 步骤=查询失败 类型={} 城市={} 原因={}", queryType, city, error.getMessage(), error);
    }
}
