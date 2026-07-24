package com.example.ilinkbot.service.date;

import com.example.ilinkbot.model.date.DateResult;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 使用 Java 日期 API 解析中文相对日期和绝对日期。 */
@Service
public class DateService {

    public static final String INVALID_DATE_EXPRESSION = "INVALID_DATE_EXPRESSION";
    public static final String UNSUPPORTED_DATE_EXPRESSION = "UNSUPPORTED_DATE_EXPRESSION";
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CHINESE_DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu年M月d日");
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern CHINESE_DATE = Pattern.compile("^\\d{4}年\\d{1,2}月\\d{1,2}日$");
    private static final Pattern EXPLICIT_WEEKDAY = Pattern.compile(
            "^(本周|这周|上周|上上周|下周|下下周)([一二三四五六日天])$");
    private static final Pattern UPCOMING_WEEKDAY = Pattern.compile("^(?:周|星期|礼拜)([一二三四五六日天])$");
    private static final Map<String, Integer> RELATIVE_DAY_OFFSETS = Map.of(
            "大前天", -3, "前天", -2, "昨天", -1, "今天", 0,
            "今日", 0, "明天", 1, "后天", 2, "大后天", 3);
    private static final Map<String, Integer> WEEK_OFFSETS = Map.of(
            "上上周", -2, "上周", -1, "本周", 0, "这周", 0, "下周", 1, "下下周", 2);

    private final Clock clock;

    /** 创建使用中国标准时间的日期服务。 */
    @Autowired
    public DateService() {
        this(Clock.system(DEFAULT_ZONE));
    }

    /** 允许测试传入固定时钟，避免测试依赖实际日期。 */
    DateService(Clock clock) {
        this.clock = clock;
    }

    /** 解析相对日期、星期表达式或绝对日期。 */
    public DateResult resolve(String expression) {
        if (!StringUtils.hasText(expression)) {
            return DateResult.failure(expression, INVALID_DATE_EXPRESSION, "date expression is required");
        }
        String normalized = expression.trim().replaceAll("\\s+", "");
        LocalDate today = LocalDate.now(clock.withZone(DEFAULT_ZONE));
        Integer relativeOffset = RELATIVE_DAY_OFFSETS.get(normalized);
        if (relativeOffset != null) {
            return success(normalized, today.plusDays(relativeOffset));
        }
        LocalDate absoluteDate = parseAbsoluteDate(normalized);
        if (absoluteDate != null) {
            return success(normalized, absoluteDate);
        }
        Matcher explicitWeekday = EXPLICIT_WEEKDAY.matcher(normalized);
        if (explicitWeekday.matches()) {
            return success(normalized, dateInRelativeWeek(today, WEEK_OFFSETS.get(explicitWeekday.group(1)),
                    parseDayOfWeek(explicitWeekday.group(2))));
        }
        Matcher upcomingWeekday = UPCOMING_WEEKDAY.matcher(normalized);
        if (upcomingWeekday.matches()) {
            return success(normalized, today.with(TemporalAdjusters.nextOrSame(
                    parseDayOfWeek(upcomingWeekday.group(1)))));
        }
        return DateResult.failure(normalized, UNSUPPORTED_DATE_EXPRESSION,
                "date expression is not supported");
    }

    /** 尝试解析 ISO 日期或中文年月日，无法解析时返回 null。 */
    private LocalDate parseAbsoluteDate(String expression) {
        try {
            if (ISO_DATE.matcher(expression).matches()) {
                return LocalDate.parse(expression);
            }
            if (CHINESE_DATE.matcher(expression).matches()) {
                return LocalDate.parse(expression, CHINESE_DATE_FORMATTER);
            }
        } catch (DateTimeParseException exception) {
            return null;
        }
        return null;
    }

    /** 根据周偏移和星期计算明确日期，周一视为每周第一天。 */
    private LocalDate dateInRelativeWeek(LocalDate today, int weekOffset, DayOfWeek target) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return monday.plusWeeks(weekOffset).plusDays(target.getValue() - 1L);
    }

    /** 将中文星期字符转换为 Java DayOfWeek。 */
    private DayOfWeek parseDayOfWeek(String value) {
        return switch (value) {
            case "一" -> DayOfWeek.MONDAY;
            case "二" -> DayOfWeek.TUESDAY;
            case "三" -> DayOfWeek.WEDNESDAY;
            case "四" -> DayOfWeek.THURSDAY;
            case "五" -> DayOfWeek.FRIDAY;
            case "六" -> DayOfWeek.SATURDAY;
            case "日", "天" -> DayOfWeek.SUNDAY;
            default -> throw new IllegalArgumentException("unsupported weekday");
        };
    }

    /** 创建包含日期、星期和时区的成功结果。 */
    private DateResult success(String expression, LocalDate date) {
        return DateResult.success(expression, date.toString(), chineseDayOfWeek(date.getDayOfWeek()),
                DEFAULT_ZONE.getId());
    }

    /** 将 Java 星期枚举转换为中文显示值。 */
    private String chineseDayOfWeek(DayOfWeek dayOfWeek) {
        return switch (dayOfWeek) {
            case MONDAY -> "星期一";
            case TUESDAY -> "星期二";
            case WEDNESDAY -> "星期三";
            case THURSDAY -> "星期四";
            case FRIDAY -> "星期五";
            case SATURDAY -> "星期六";
            case SUNDAY -> "星期日";
        };
    }
}
