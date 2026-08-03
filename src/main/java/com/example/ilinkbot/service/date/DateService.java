package com.example.ilinkbot.service.date;

import com.example.ilinkbot.model.date.DateResult;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class DateService {
    public static final String INVALID_DATE_EXPRESSION = "INVALID_DATE_EXPRESSION";
    public static final String UNSUPPORTED_DATE_EXPRESSION = "UNSUPPORTED_DATE_EXPRESSION";
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CHINESE_DATE_FORMATTER = DateTimeFormatter.ofPattern("uuuu年M月d日");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern ISO_DATE = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");
    private static final Pattern CHINESE_DATE = Pattern.compile("^\\d{4}年\\d{1,2}月\\d{1,2}日$");
    private static final Pattern EXPLICIT_WEEKDAY = Pattern.compile(
            "^(本周|这周|上周|上上周|下周|下下周)([一二三四五六日天])$");
    private static final Pattern UPCOMING_WEEKDAY = Pattern.compile("^(?:周|星期|礼拜)([一二三四五六日天])$");
    // 新增：匹配 X分钟后 / X小时后
    private static final Pattern OFFSET_MINUTE = Pattern.compile("^(\\d+)分钟后$");
    private static final Pattern OFFSET_HOUR = Pattern.compile("^(\\d+)小时后$");
    private static final Map<String, Integer> RELATIVE_DAY_OFFSETS = Map.of(
            "大前天", -3, "前天", -2, "昨天", -1, "今天", 0,
            "今日", 0, "明天", 1, "后天", 2, "大后天", 3);
    private static final Map<String, Integer> WEEK_OFFSETS = Map.of(
            "上上周", -2, "上周", -1, "本周", 0, "这周", 0, "下周", 1, "下下周", 2);
    private static final Set<String> CURRENT_TIME_EXPRESSIONS = Set.of(
            "现在", "现在几点", "现在时间", "当前时间");
    private final Clock clock;
    @Autowired
    public DateService() {
        this(Clock.system(DEFAULT_ZONE));
    }
    DateService(Clock clock) {
        this.clock = clock;
    }
    public DateResult resolve(String expression) {
        if (!StringUtils.hasText(expression)) {
            return DateResult.failure(expression, INVALID_DATE_EXPRESSION, "date expression is required");
        }
        String normalized = expression.trim().replaceAll("\\s+", "");
        LocalDateTime nowDateTime = LocalDateTime.now(clock.withZone(DEFAULT_ZONE));
        LocalDate today = nowDateTime.toLocalDate();

        // 1. 匹配 N分钟后
        Matcher minuteMatcher = OFFSET_MINUTE.matcher(normalized);
        if (minuteMatcher.matches()) {
            long minutes = Long.parseLong(minuteMatcher.group(1));
            LocalDateTime target = nowDateTime.plusMinutes(minutes);
            return fullTimeSuccess(normalized, target);
        }
        // 2. 匹配 N小时后
        Matcher hourMatcher = OFFSET_HOUR.matcher(normalized);
        if (hourMatcher.matches()) {
            long hours = Long.parseLong(hourMatcher.group(1));
            LocalDateTime target = nowDateTime.plusHours(hours);
            return fullTimeSuccess(normalized, target);
        }
        // 2.5 当前时刻（现在几点/当前时间）
        if (CURRENT_TIME_EXPRESSIONS.contains(normalized)) {
            return fullTimeSuccess(normalized, nowDateTime);
        }
        // 3. 原有相对天数（今天/明天）
        Integer relativeOffset = RELATIVE_DAY_OFFSETS.get(normalized);
        if (relativeOffset != null) {
            LocalDateTime targetDay = today.plusDays(relativeOffset).atStartOfDay();
            return fullTimeSuccess(normalized, targetDay);
        }
        // 4. 绝对日期 2026-07-27 / 2026年7月27日
        LocalDate absoluteDate = parseAbsoluteDate(normalized);
        if (absoluteDate != null) {
            LocalDateTime targetDay = absoluteDate.atStartOfDay();
            return fullTimeSuccess(normalized, targetDay);
        }
        // 5. 本周/下周周一、周二等
        Matcher explicitWeekday = EXPLICIT_WEEKDAY.matcher(normalized);
        if (explicitWeekday.matches()) {
            LocalDate weekDate = dateInRelativeWeek(today, WEEK_OFFSETS.get(explicitWeekday.group(1)),
                    parseDayOfWeek(explicitWeekday.group(2)));
            LocalDateTime targetDay = weekDate.atStartOfDay();
            return fullTimeSuccess(normalized, targetDay);
        }
        // 6. 周五、下周一简写
        Matcher upcomingWeekday = UPCOMING_WEEKDAY.matcher(normalized);
        if (upcomingWeekday.matches()) {
            LocalDate weekDate = today.with(TemporalAdjusters.nextOrSame(
                    parseDayOfWeek(upcomingWeekday.group(1))));
            LocalDateTime targetDay = weekDate.atStartOfDay();
            return fullTimeSuccess(normalized, targetDay);
        }
        return DateResult.failure(normalized, UNSUPPORTED_DATE_EXPRESSION,
                "不支持该时间表达式，支持：今天、明天、现在几点、3分钟后、2小时后、2026-07-27、下周一");
    }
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
    private LocalDate dateInRelativeWeek(LocalDate today, int weekOffset, DayOfWeek target) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return monday.plusWeeks(weekOffset).plusDays(target.getValue() - 1L);
    }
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
    // 返回完整带时分秒的日期结果
    private DateResult fullTimeSuccess(String expression, LocalDateTime dateTime) {
        String dateStr = dateTime.format(DateTimeFormatter.ISO_LOCAL_DATE);
        String time = dateTime.format(TIME_FORMAT);
        String week = chineseDayOfWeek(dateTime.getDayOfWeek());
        return DateResult.success(expression, dateStr, time, week, DEFAULT_ZONE.getId());
    }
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
