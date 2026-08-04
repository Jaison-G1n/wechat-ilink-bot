package com.example.ilinkbot.routing;

import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.weather.WeatherRequest;
import com.example.ilinkbot.model.weather.WeatherResult;
import com.example.ilinkbot.service.date.DateService;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import com.example.ilinkbot.service.weather.WeatherService;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 尚未迁移的只读旧能力：直接调用现有 Service 执行，不经过模型 Tool 循环。 */
@Component
@RequiredArgsConstructor
public class LegacyReadOnlyDelegate {

    private static final Pattern LOCATION = Pattern.compile("([\\u4e00-\\u9fa5]{2,8}?)(?:的)?(?:天气|会下雨|下雨|气温|温度|空气质量)");
    private static final Pattern DATE_EXPRESSION = Pattern.compile(
            "(今天|明天|后天|昨天|大前天|前天|本周[一二三四五六日天]|这周[一二三四五六日天]|下周[一二三四五六日天]"
                    + "|\\d{1,2}月\\d{1,2}日|现在几点|当前时间|现在时间|\\d+分钟后|\\d+小时后)");

    private final WeatherService weatherService;
    private final DateService dateService;
    private final PantryService pantryService;
    private final BotUserResolver userResolver;

    public Optional<String> execute(RequestContext context, RouteDecision decision) {
        LegacyIntentType type = LegacyIntentType.valueOf(decision.actionCode());
        return switch (type) {
            case WEATHER_QUERY -> weather(context.originalText());
            case DATE_QUERY -> date(context.originalText());
            case PANTRY_QUERY -> pantry(context);
        };
    }

    private Optional<String> weather(String text) {
        Matcher matcher = LOCATION.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        WeatherResult result = weatherService.query(new WeatherRequest(matcher.group(1), null));
        if (!result.success()) {
            return Optional.of("天气查询暂时不可用：" + result.errorMessage());
        }
        StringBuilder reply = new StringBuilder(result.location()).append(" ")
                .append(result.date() == null ? "今天" : result.date());
        if (StringUtils.hasText(result.weather())) {
            reply.append("，").append(result.weather());
        }
        if (StringUtils.hasText(result.temperatureCelsius())) {
            reply.append("，气温 ").append(result.temperatureCelsius()).append("℃");
        } else if (StringUtils.hasText(result.maximumTemperatureCelsius())) {
            reply.append("，气温 ").append(result.minimumTemperatureCelsius()).append("~")
                    .append(result.maximumTemperatureCelsius()).append("℃");
        }
        if (StringUtils.hasText(result.precipitationMillimeters())) {
            reply.append("，降水 ").append(result.precipitationMillimeters()).append("mm");
        }
        if (StringUtils.hasText(result.humidityPercent())) {
            reply.append("，湿度 ").append(result.humidityPercent()).append("%");
        }
        return Optional.of(reply.append("。").toString());
    }

    private Optional<String> date(String text) {
        Matcher matcher = DATE_EXPRESSION.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        DateResult result = dateService.resolve(matcher.group(1));
        if (!result.success()) {
            return Optional.empty();
        }
        if (StringUtils.hasText(result.time())) {
            return Optional.of("现在是" + result.date() + " " + result.time()
                    + (StringUtils.hasText(result.dayOfWeek()) ? "，" + result.dayOfWeek() : "") + "。");
        }
        return Optional.of("今天是" + result.date() + (StringUtils.hasText(result.dayOfWeek())
                ? "，" + result.dayOfWeek() : ""));
    }

    private Optional<String> pantry(RequestContext context) {
        long databaseUserId;
        try {
            databaseUserId = userResolver.requireDatabaseUserId(context.userId());
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
        PantryResult result = pantryService.listByDatabaseUserId(databaseUserId);
        if (!result.success() || result.items() == null || result.items().isEmpty()) {
            return Optional.of("冰箱里目前没有记录到库存。");
        }
        String items = result.items().stream()
                .map(item -> item.name() + " " + item.quantity().stripTrailingZeros().toPlainString() + item.unit())
                .reduce((left, right) -> left + "、" + right).orElse("");
        return Optional.of("冰箱里有：" + items + "。");
    }
}
