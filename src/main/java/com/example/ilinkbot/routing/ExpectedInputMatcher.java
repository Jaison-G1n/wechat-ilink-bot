package com.example.ilinkbot.routing;

import com.example.ilinkbot.context.ClockProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 本地 ExpectedInput 匹配：金额/人数/日期/距离/时长等直接解析，不调用模型。 */
@Component
@RequiredArgsConstructor
public class ExpectedInputMatcher {

    private static final Map<String, Integer> CN_DIGITS = Map.ofEntries(
            Map.entry("零", 0), Map.entry("一", 1), Map.entry("二", 2), Map.entry("两", 2),
            Map.entry("三", 3), Map.entry("四", 4), Map.entry("五", 5), Map.entry("六", 6),
            Map.entry("七", 7), Map.entry("八", 8), Map.entry("九", 9));
    private static final Pattern ARABIC = Pattern.compile("\\d+(?:\\.\\d+)?");
    private static final Pattern CN_NUM = Pattern.compile("[零一二两三四五六七八九十百]+");
    private static final Pattern MONEY_WITH_CONTEXT = Pattern.compile(
            "(?:预算|不超过|控制在|大约|约|左右|最多|上限|限制在)\\s*(?:是|为)?\\s*(\\d+(?:\\.\\d+)?|[" + "零一二两三四五六七八九十百" + "]+)");
    private static final Pattern MONEY_WITH_UNIT = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(?:元|块|rmb|￥)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DURATION_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(分钟|小时|min|h)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DISTANCE_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(公里|千米|km|米|m)", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUANTITY_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?)\\s*(kg|g|千克|公斤|克|毫升|ml|l|升|个|颗|只|枚|盒|袋|份)", Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_PATTERN = Pattern.compile("(\\d{4})[-/年](\\d{1,2})[-/月](\\d{1,2})日?");
    private static final Pattern TIME_PATTERN = Pattern.compile("(\\d{1,2})[:点](\\d{2})");

    private final ClockProvider clockProvider;

    public ExpectedInputMatch match(String text, List<ExpectedInputSchema> schemas) {
        if (schemas == null || schemas.isEmpty() || !StringUtils.hasText(text)) {
            return new ExpectedInputMatch(Map.of(), schemas == null ? List.of() : schemas.stream()
                    .filter(ExpectedInputSchema::required)
                    .map(schema -> new MissingField(schema.field(), "缺少" + schema.field()))
                    .toList(), false);
        }
        Map<String, Object> matched = new LinkedHashMap<>();
        List<MissingField> missing = new ArrayList<>();
        for (ExpectedInputSchema schema : schemas) {
            Object value = tryParse(schema, text.trim());
            if (value != null) {
                matched.put(schema.field(), value);
            } else if (schema.required()) {
                missing.add(new MissingField(schema.field(), StringUtils.hasText(schema.question())
                        ? schema.question() : "需要补充" + schema.field()));
            }
        }
        boolean mismatch = matched.isEmpty() && hasNumericOrUnitSignal(text);
        return new ExpectedInputMatch(matched, missing, mismatch);
    }

    private Object tryParse(ExpectedInputSchema schema, String text) {
        return switch (schema.type()) {
            case MONEY -> money(text);
            case INTEGER -> integer(text);
            case DECIMAL -> decimal(text);
            case DATE -> date(text);
            case TIME -> time(text);
            case DATETIME -> datetime(text);
            case DURATION -> duration(text);
            case DISTANCE -> distance(text, schema.unit());
            case QUANTITY -> quantity(text);
            case UNIT -> unit(text, schema.unit());
            case BOOLEAN -> bool(text);
            case ENUM -> enumValue(text, schema.enumValues());
            case ENTITY_ID -> entityId(text);
            case EXPLICIT_CONFIRMATION -> explicitConfirmation(text);
            case FREE_TEXT -> text;
        };
    }

    private Object money(String text) {
        Matcher context = MONEY_WITH_CONTEXT.matcher(text);
        if (context.find()) {
            return toNumber(context.group(1));
        }
        Matcher unit = MONEY_WITH_UNIT.matcher(text);
        if (unit.find()) {
            return Double.valueOf(unit.group(1));
        }
        String trimmed = text.trim();
        if (trimmed.matches("\\d+(\\.\\d+)?")) {
            return Double.valueOf(trimmed);
        }
        return null;
    }

    private Object integer(String text) {
        Matcher arabic = ARABIC.matcher(text);
        if (arabic.find()) {
            return Integer.valueOf(arabic.group());
        }
        Matcher cn = CN_NUM.matcher(text);
        if (cn.find()) {
            return chineseNumber(cn.group());
        }
        return null;
    }

    private Object decimal(String text) {
        Matcher matcher = Pattern.compile("\\d+\\.\\d+").matcher(text);
        return matcher.find() ? Double.valueOf(matcher.group()) : null;
    }

    private Object date(String text) {
        Matcher matcher = DATE_PATTERN.matcher(text);
        if (matcher.find()) {
            return LocalDate.of(Integer.parseInt(matcher.group(1)),
                    Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3))).toString();
        }
        LocalDate today = LocalDate.now(clockProvider.clock());
        if (text.contains("今天")) {
            return today.toString();
        }
        if (text.contains("明天")) {
            return today.plusDays(1).toString();
        }
        if (text.contains("后天")) {
            return today.plusDays(2).toString();
        }
        return null;
    }

    private Object time(String text) {
        Matcher matcher = TIME_PATTERN.matcher(text);
        return matcher.find() ? String.format("%02d:%02d", Integer.parseInt(matcher.group(1)),
                Integer.parseInt(matcher.group(2))) : null;
    }

    private Object datetime(String text) {
        String date = (String) date(text);
        String time = (String) time(text);
        return date != null && time != null ? date + " " + time : null;
    }

    private Object duration(String text) {
        Matcher matcher = DURATION_PATTERN.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        double value = Double.parseDouble(matcher.group(1));
        String unit = matcher.group(2).toLowerCase(Locale.ROOT);
        int minutes = unit.startsWith("h") || unit.equals("小时") ? (int) Math.round(value * 60)
                : (int) Math.round(value);
        return minutes;
    }

    private Object distance(String text, String schemaUnit) {
        Matcher matcher = DISTANCE_PATTERN.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        double value = Double.parseDouble(matcher.group(1));
        String unit = matcher.group(2).toLowerCase(Locale.ROOT);
        double km = switch (unit) {
            case "米", "m" -> value / 1000.0;
            default -> value;
        };
        return "km".equalsIgnoreCase(schemaUnit == null ? "" : schemaUnit) ? km : value;
    }

    private Object quantity(String text) {
        Matcher matcher = QUANTITY_PATTERN.matcher(text);
        return matcher.find() ? new QuantityValue(new BigDecimal(matcher.group(1)), matcher.group(2)) : null;
    }

    private Object unit(String text, String expectedUnit) {
        return StringUtils.hasText(expectedUnit) && text.contains(expectedUnit) ? expectedUnit : null;
    }

    private Object bool(String text) {
        if (containsAny(text, "是", "要", "需要", "有", "可以", "行", "会")) {
            return true;
        }
        if (containsAny(text, "不", "否", "不要", "没有", "不可以", "不用")) {
            return false;
        }
        return null;
    }

    private Object enumValue(String text, List<String> enumValues) {
        if (enumValues == null) {
            return null;
        }
        String direct = enumValues.stream().filter(value -> text.contains(value)).findFirst().orElse(null);
        if (direct != null) {
            return direct;
        }
        return enumValues.stream()
                .filter(value -> {
                    String synonym = ENUM_SYNONYMS.get(value);
                    return synonym != null && text.contains(synonym);
                })
                .findFirst()
                .orElse(null);
    }

    private static final Map<String, String> ENUM_SYNONYMS = Map.of(
            "RUNNING", "跑步",
            "WALKING", "走路",
            "CYCLING", "骑行",
            "SWIMMING", "游泳",
            "STRENGTH", "力量",
            "SEDENTARY", "久坐",
            "LIGHTLY_ACTIVE", "轻度",
            "MODERATELY_ACTIVE", "中度",
            "VERY_ACTIVE", "高度",
            "EXTRA_ACTIVE", "额外");

    private Object entityId(String text) {
        String trimmed = text.trim();
        return StringUtils.hasText(trimmed) ? trimmed : null;
    }

    private Object explicitConfirmation(String text) {
        return containsAny(text, "确认", "同意", "确定", "是") ? true : null;
    }

    public record QuantityValue(BigDecimal value, String unit) {
    }

    private boolean hasNumericOrUnitSignal(String text) {
        return ARABIC.matcher(text).find()
                || containsAny(text, "元", "块", "人", "分钟", "小时", "公里", "千米", "米", "公斤", "千克", "克",
                "毫升", "升", "个", "份", "预算", "左右", "约", "十", "百");
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) {
            if (text.contains(value)) {
                return true;
            }
        }
        return false;
    }

    private Double toNumber(String value) {
        if (value.matches("\\d+(\\.\\d+)?")) {
            return Double.valueOf(value);
        }
        Integer chinese = chineseNumber(value);
        return chinese == null ? null : chinese.doubleValue();
    }

    public static Integer chineseNumber(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        int total = 0;
        int section = 0;
        int number = 0;
        for (int i = 0; i < value.length(); i++) {
            Integer digit = CN_DIGITS.get(String.valueOf(value.charAt(i)));
            if (digit != null) {
                number = digit;
            } else {
                char c = value.charAt(i);
                if (c == '十') {
                    section += (number == 0 ? 1 : number) * 10;
                    number = 0;
                } else if (c == '百') {
                    section += (number == 0 ? 1 : number) * 100;
                    number = 0;
                } else {
                    return null;
                }
            }
        }
        total = section + number;
        return total == 0 ? null : total;
    }
}
