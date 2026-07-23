package com.example.ilinkbot.client;

import com.example.ilinkbot.config.QWeatherProperties;
import com.example.ilinkbot.exception.QWeatherException;
import com.example.ilinkbot.model.weather.CurrentWeather;
import com.example.ilinkbot.model.weather.DailyWeather;
import com.example.ilinkbot.model.weather.QWeatherLocation;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/** 使用和风天气独立 API Host 和 API Key 调用城市及天气接口。 */
@Slf4j
@Component
public class QWeatherHttpClient implements QWeatherGateway {

    private static final String SUCCESS_CODE = "200";

    private final QWeatherProperties properties;
    private final ObjectMapper objectMapper;

    public QWeatherHttpClient(QWeatherProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 将自然语言城市名称转换为和风天气 LocationID。 */
    @Override
    public QWeatherLocation lookupLocation(String city) {
        JsonNode root = request("/geo/v2/city/lookup", Map.of("location", city));
        JsonNode locations = root.path("location");
        if (!locations.isArray() || locations.isEmpty()) {
            throw new QWeatherException("没有找到城市：" + city);
        }
        JsonNode first = locations.get(0);
        String locationId = first.path("id").asText("");
        if (!StringUtils.hasText(locationId)) {
            throw new QWeatherException("城市搜索结果缺少 LocationID");
        }
        return new QWeatherLocation(
                locationId,
                first.path("name").asText(city),
                first.path("adm1").asText(""),
                first.path("country").asText("")
        );
    }

    /** 根据 LocationID 查询实时天气观测结果。 */
    @Override
    public CurrentWeather getCurrentWeather(String locationId) {
        JsonNode now = request("/v7/weather/now", Map.of("location", locationId)).path("now");
        if (!now.isObject() || now.isEmpty()) {
            throw new QWeatherException("实时天气结果为空");
        }
        return new CurrentWeather(
                now.path("obsTime").asText(""), now.path("text").asText(""),
                now.path("temp").asText(""), now.path("feelsLike").asText(""),
                now.path("humidity").asText(""), now.path("windDir").asText(""),
                now.path("windScale").asText(""), now.path("precip").asText("")
        );
    }

    /** 查询未来逐日预报，接口路径由和风天气支持的天数决定。 */
    @Override
    public List<DailyWeather> getDailyForecast(String locationId, int days) {
        JsonNode daily = request("/v7/weather/" + days + "d", Map.of("location", locationId)).path("daily");
        if (!daily.isArray() || daily.isEmpty()) {
            throw new QWeatherException("未来天气预报结果为空");
        }
        List<DailyWeather> results = new ArrayList<>();
        daily.forEach(item -> results.add(parseForecastDay(item)));
        return results;
    }

    /** 查询过去某一天的天气，日期按和风天气要求转换为 yyyyMMdd。 */
    @Override
    public DailyWeather getHistoricalWeather(String locationId, LocalDate date) {
        JsonNode root = request("/v7/historical/weather", Map.of(
                "location", locationId,
                "date", date.format(DateTimeFormatter.BASIC_ISO_DATE),
                "unit", "m"
        ));
        JsonNode daily = root.path("weatherDaily");
        if (!daily.isObject() || daily.isEmpty()) {
            throw new QWeatherException("历史天气结果为空");
        }
        String weatherSummary = summarizeHistoricalConditions(root.path("weatherHourly"));
        return new DailyWeather(
                daily.path("date").asText(date.toString()), weatherSummary, weatherSummary,
                daily.path("tempMin").asText(""), daily.path("tempMax").asText(""),
                daily.path("humidity").asText(""), daily.path("precip").asText(""),
                daily.path("windDir").asText(""), daily.path("windScale").asText("")
        );
    }

    /** 将未来预报 JSON 转为项目统一的单日天气模型。 */
    private DailyWeather parseForecastDay(JsonNode item) {
        return new DailyWeather(
                item.path("fxDate").asText(""), item.path("textDay").asText(""),
                item.path("textNight").asText(""), item.path("tempMin").asText(""),
                item.path("tempMax").asText(""), item.path("humidity").asText(""),
                item.path("precip").asText(""), item.path("windDirDay").asText(""),
                item.path("windScaleDay").asText("")
        );
    }

    /** 从历史逐小时数据中提取去重后的天气现象摘要。 */
    private String summarizeHistoricalConditions(JsonNode hourly) {
        if (!hourly.isArray()) {
            return "";
        }
        Set<String> conditions = new LinkedHashSet<>();
        hourly.forEach(item -> {
            String condition = item.path("text").asText("");
            if (StringUtils.hasText(condition) && conditions.size() < 4) {
                conditions.add(condition);
            }
        });
        return String.join("、", conditions);
    }

    /** 执行带 API Key 的和风天气 GET 请求并校验业务状态码。 */
    private JsonNode request(String path, Map<String, String> parameters) {
        String validationError = properties.validationError();
        if (StringUtils.hasText(validationError)) {
            throw new QWeatherException(validationError);
        }
        long startedAt = System.nanoTime();
        try {
            log.info("流程=天气工具 步骤=请求和风天气 接口={} 参数={}", path, parameters);
            String responseBody = WebClient.builder()
                    .baseUrl(properties.normalizedApiHost())
                    .defaultHeader("X-QW-Api-Key", properties.getApiKey())
                    .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .build()
                    .get()
                    .uri(builder -> {
                        builder.path(path);
                        parameters.forEach(builder::queryParam);
                        return builder.queryParam("lang", "zh").build();
                    })
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(properties.getTimeout())
                    .block();
            if (!StringUtils.hasText(responseBody)) {
                throw new QWeatherException("和风天气返回空响应");
            }
            JsonNode root = parseResponse(responseBody);
            String code = root.path("code").asText("");
            if (!SUCCESS_CODE.equals(code)) {
                throw new QWeatherException("和风天气请求失败，业务状态码=" + code);
            }
            log.info("流程=天气工具 步骤=和风天气响应成功 接口={} 耗时={}ms", path, elapsedMillis(startedAt));
            return root;
        } catch (QWeatherException e) {
            throw e;
        } catch (WebClientResponseException e) {
            throw new QWeatherException("和风天气 HTTP 请求失败，状态码=" + e.getStatusCode().value(), e);
        } catch (WebClientRequestException e) {
            String detail = e.getMostSpecificCause() == null ? e.getMessage() : e.getMostSpecificCause().getMessage();
            throw new QWeatherException("和风天气连接失败：" + detail, e);
        } catch (RuntimeException e) {
            if (hasCause(e, TimeoutException.class)) {
                throw new QWeatherException("和风天气请求超时", e);
            }
            throw new QWeatherException("和风天气网络请求失败", e);
        }
    }

    /** 使用项目现有 ObjectMapper 解析 JSON，隔离 WebFlux 的 Jackson 版本。 */
    private JsonNode parseResponse(String responseBody) {
        try {
            return objectMapper.readTree(responseBody);
        } catch (IOException e) {
            throw new QWeatherException("和风天气响应 JSON 解析失败", e);
        }
    }

    private boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable current = error;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
