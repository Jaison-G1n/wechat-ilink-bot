package com.example.ilinkbot.service.health;

import com.example.ilinkbot.model.exercise.RecordActivityRequest;
import com.example.ilinkbot.model.health.HealthPlanningParseResult;
import com.example.ilinkbot.model.health.HealthPlanningRequest;
import com.example.ilinkbot.model.health.Ingredient;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
@Slf4j
public class HealthPlanningRequestParser {
    private static final Pattern PEOPLE = Pattern.compile("(\\d+)\\s*(?:个)?人");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*分钟");
    private static final Pattern BUDGET = Pattern.compile("预算\\s*(\\d+(?:\\.\\d+)?)\\s*(?:元|块)?");
    private static final Pattern CALORIES = Pattern.compile("(?:已摄入|吃了|摄入)\\D{0,8}(\\d+(?:\\.\\d+)?)\\s*(?:kcal|千卡|大卡)", Pattern.CASE_INSENSITIVE);
    private static final List<String> KNOWN_INGREDIENTS = List.of(
            "鸡蛋", "鸡胸肉", "西兰花", "番茄", "白菜", "大米", "米饭", "牛肉", "猪里脊", "豆腐", "土豆", "胡萝卜", "黄瓜");

    public HealthPlanningParseResult parse(String text) {
        return parse(text, null);
    }

    public HealthPlanningParseResult parse(String text, HealthPlanningRequest previous) {
        if (!StringUtils.hasText(text)) {
            return new HealthPlanningParseResult(false, false, null, List.of("text"), List.of(),
                    "INVALID_REQUEST", "健康规划文本不能为空");
        }
        List<String> warnings = new ArrayList<>();
        PeopleResolution peopleResolution = resolvePeopleCount(text, previous);
        Integer people = peopleResolution.peopleCount();
        if (peopleResolution.warning() != null) warnings.add(peopleResolution.warning());
        log.info("流程=健康规划解析 步骤=人数识别 来源={}", peopleResolution.source());

        Integer minutes = coalesce(lastInt(MINUTES, text), previous == null ? null : previous.availableMinutes());
        Double budget = coalesce(firstDouble(BUDGET, text), previous == null ? null : previous.budget());
        Double consumed = coalesce(firstDouble(CALORIES, text), previous == null ? null : previous.consumedCalories());
        if (consumed == null) warnings.add("未提供当天已摄入热量，将使用参考晚餐区间，不视为实际摄入记录。");

        List<String> parsedEquipment = parseEquipment(text);
        List<String> equipment = !parsedEquipment.isEmpty() ? parsedEquipment
                : previous == null ? List.of() : previous.equipment();
        String parsedLocation = text.contains("健身房") ? "GYM"
                : text.contains("家里") || text.contains("居家") ? "HOME" : null;
        String location = coalesce(parsedLocation, previous == null ? null : previous.location());
        String parsedIntensity = text.contains("低强度") ? "LOW" : text.contains("高强度") ? "HIGH"
                : text.contains("中等强度") ? "MODERATE" : null;
        String intensity = coalesce(parsedIntensity, previous == null ? null : previous.maxIntensity());
        if (equipment.isEmpty()) warnings.add("未提供器材条件，规划时不得假定已有器材。");
        if (location == null) warnings.add("未提供运动地点，规划时不得假定地点。");
        if (intensity == null) warnings.add("未提供最大运动强度，规划需遵守健康档案和安全边界。");

        List<Ingredient> parsedIngredients = KNOWN_INGREDIENTS.stream().filter(text::contains)
                .map(name -> new Ingredient(name, null, null)).toList();
        List<Ingredient> ingredients = !parsedIngredients.isEmpty() ? parsedIngredients
                : previous == null ? List.of() : previous.availableIngredients();
        if (!ingredients.isEmpty()) warnings.add("消息中的库存食材未提供数量，仅作为本轮候选，不写入库存。");

        List<RecordActivityRequest> activities = parseCompletedActivities(text, warnings);
        boolean persistActivities = containsAny(text, "记录", "保存这次运动", "记下来");
        boolean savePlan = containsAny(text, "保存运动计划", "保存这个计划", "把计划存下来");
        String restrictions = text.contains("不吃辣") ? "不吃辣"
                : previous == null ? null : previous.dietaryRestrictions();

        List<String> missing = new ArrayList<>();
        if (people == null || people <= 0) missing.add("peopleCount");
        if (minutes == null || minutes <= 0) missing.add("availableMinutes");
        HealthPlanningRequest request = new HealthPlanningRequest(people, minutes, budget, equipment, location, intensity,
                restrictions, consumed, ingredients, activities, persistActivities, savePlan, text.trim());
        return new HealthPlanningParseResult(true, missing.isEmpty(), request, missing, warnings, null, null);
    }

    private PeopleResolution resolvePeopleCount(String text, HealthPlanningRequest previous) {
        Integer explicit = firstInt(PEOPLE, text);
        if (explicit != null && explicit > 0) return new PeopleResolution(explicit, "EXPLICIT", null);
        if (hasMultiplePeopleSignal(text)) return new PeopleResolution(null, "MULTI_PERSON_MISSING", null);
        if (firstPersonPlanning(text)) return new PeopleResolution(1, "FIRST_PERSON", null);
        if (previous != null && previous.peopleCount() != null && previous.peopleCount() > 0) {
            return new PeopleResolution(previous.peopleCount(), "CONTEXT", null);
        }
        return new PeopleResolution(1, "DEFAULT_SINGLE", "未说明人数，暂按1人规划。");
    }

    private List<RecordActivityRequest> parseCompletedActivities(String text, List<String> warnings) {
        if (!containsAny(text, "跑了", "走了", "骑了", "游了", "练了")) return List.of();
        Integer duration = firstInt(MINUTES, text);
        if (duration == null) {
            warnings.add("已完成运动缺少明确时长，不能计算或保存实际消耗。");
            return List.of();
        }
        RecordActivityRequest request = new RecordActivityRequest();
        request.setType(text.contains("跑") ? "RUNNING" : text.contains("骑") ? "CYCLING"
                : text.contains("游") ? "SWIMMING" : text.contains("力量") ? "STRENGTH" : "WALKING");
        request.setDurationMinutes(duration);
        if (text.contains("低强度")) request.setIntensity("LOW");
        else if (text.contains("高强度")) request.setIntensity("HIGH");
        else if (text.contains("中等强度")) request.setIntensity("MODERATE");
        else warnings.add("已完成运动缺少明确强度，不会静默假定中等强度。");
        return List.of(request);
    }

    private List<String> parseEquipment(String text) {
        List<String> values = new ArrayList<>();
        if (text.contains("无器械")) values.add("NONE");
        if (text.contains("哑铃")) values.add("DUMBBELL");
        if (text.contains("弹力带")) values.add("RESISTANCE_BAND");
        return List.copyOf(values);
    }

    private boolean firstPersonPlanning(String text) {
        if (containsAny(text, "查看", "查询", "显示")) return false;
        return containsAny(text, "帮我", "我今天", "我今晚", "我正在", "我的健康档案",
                "我的资料", "结合我的", "我想", "我需要", "为我安排", "为我规划")
                && !hasMultiplePeopleSignal(text);
    }

    private boolean hasMultiplePeopleSignal(String text) {
        return containsAny(text, "我们", "咱们", "朋友", "家人", "同事", "聚餐", "几个人");
    }

    private boolean containsAny(String text, String... values) {
        for (String value : values) if (text.contains(value)) return true;
        return false;
    }

    private Integer firstInt(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private Integer lastInt(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        Integer value = null;
        while (matcher.find()) value = Integer.valueOf(matcher.group(1));
        return value;
    }

    private Double firstDouble(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text.toLowerCase(Locale.ROOT));
        return matcher.find() ? Double.valueOf(matcher.group(1)) : null;
    }

    private <T> T coalesce(T current, T previous) {
        return current != null ? current : previous;
    }

    private record PeopleResolution(Integer peopleCount, String source, String warning) {}
}
