package com.example.ilinkbot.service.weekly;

import com.alibaba.fastjson2.JSON;
import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.weekly.WeeklyDayPlan;
import com.example.ilinkbot.model.weekly.WeeklyMenuGenerationResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 一次模型调用生成完整七天菜单，不调用晚餐、营养、采购等业务工具。 */
@Slf4j
@Service
public class WeeklyMenuGenerationService {

    private static final int DAYS = 7;
    private final ChatClient chatClient;
    private final String modelName;

    /** 周计划使用轻量 plainChatClient，避免误用带工具循环的高延迟 Agent 模型。 */
    @Autowired
    public WeeklyMenuGenerationService(@Qualifier("plainChatClient") ChatClient baseChatClient,
            LargeLanguageModelProperties properties) {
        this.chatClient = baseChatClient.mutate()
                .defaultSystem("你是七日菜单规划器，只返回符合响应结构的七天菜单，不调用任何工具。")
                .build();
        this.modelName = properties == null ? "plainChatClient" : properties.getPlainModel();
    }

    /** 保留 ChatModel 构造方式，方便脱离 Spring 的单元测试和旧调用方使用。 */
    public WeeklyMenuGenerationService(ChatModel chatModel) {
        this(ChatClient.builder(chatModel).build());
    }

    private WeeklyMenuGenerationService(ChatClient baseChatClient) {
        this.chatClient = baseChatClient.mutate()
                .defaultSystem("你是七日菜单规划器，只返回符合响应结构的七天菜单，不调用任何工具。")
                .build();
        this.modelName = "ChatModel";
    }

    public WeeklyMenuGenerationResult generate(LocalDate weekStart, int peopleCount, BigDecimal budget,
            String dietaryRestrictions, List<PantryItem> pantry) {
        long startedAt = System.nanoTime();
        log.info("流程=周计划 步骤=请求专用七天菜单模型 模型={} 周一日期={} 人数={} 预算={} 库存项数={}",
                modelName, weekStart, peopleCount, budget, pantry == null ? 0 : pantry.size());
        try {
            // 使用普通文本响应再解析 JSON，避免部分模型不支持 Spring AI 的结构化输出转换。
            String raw = chatClient.prompt().user(prompt(
                    weekStart, peopleCount, budget, dietaryRestrictions, pantry)).call().content();
            WeeklyMenuResponse response = parseResponse(raw);
            WeeklyMenuGenerationResult result = validateAndMap(response, weekStart);
            if (result.success() && pantry != null && !pantry.isEmpty()) {
                List<String> unused = unusedMajorPantryItems(pantry, result.days());
                if (!unused.isEmpty()) {
                    log.warn("流程=周计划 步骤=七天菜单未使用库存主料 未使用={} 进行最多一次库存强制修复",
                            String.join("、", unused));
                    try {
                        String repairRaw = chatClient.prompt().user(promptWithPantryRepair(
                                weekStart, peopleCount, budget, dietaryRestrictions, pantry, unused))
                                .call().content();
                        WeeklyMenuGenerationResult repaired = validateAndMap(parseResponse(repairRaw), weekStart);
                        if (repaired.success()) {
                            log.info("流程=周计划 步骤=库存强制修复成功 未使用={} 模型={}",
                                    String.join("、", unused), modelName);
                            result = repaired;
                        } else {
                            log.warn("流程=周计划 步骤=库存强制修复结果无效 错误码={}，保留第一次菜单",
                                    repaired.errorCode());
                        }
                    } catch (RuntimeException repairException) {
                        log.warn("流程=周计划 步骤=库存强制修复调用失败 causeType={} 原因={}，保留第一次菜单",
                                rootCause(repairException).getClass().getSimpleName(), safeReason(repairException));
                    }
                }
            }
            if (!result.success()) {
                log.warn("流程=周计划 步骤=模型菜单结构无效 错误码={} 原因={}，改用本地降级菜单",
                        result.errorCode(), result.errorMessage());
                log.warn("流程=周计划 步骤=模型原始返回（截断）={}", summarizeRaw(raw));
                return fallbackMenu(weekStart, peopleCount, dietaryRestrictions);
            }
            log.info("流程=周计划 步骤=专用七天菜单模型完成 模型={} 成功={} 天数={} 耗时={}ms",
                    modelName, result.success(), result.days().size(), elapsedMillis(startedAt));
            return result;
        } catch (RuntimeException exception) {
            log.warn("流程=周计划 步骤=专用七天菜单模型失败 exceptionType={} causeType={} 原因={} 耗时={}ms，改用本地降级菜单",
                    exception.getClass().getSimpleName(), rootCause(exception).getClass().getSimpleName(),
                    safeReason(exception), elapsedMillis(startedAt));
            log.debug("专用七天菜单模型异常详情", exception);
            return fallbackMenu(weekStart, peopleCount, dietaryRestrictions);
        }
    }

    /** 兼容模型返回 Markdown 代码块或前后夹带说明文字的情况。 */
    private WeeklyMenuResponse parseResponse(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new IllegalStateException("模型返回为空");
        }
        String json = raw.trim();
        if (json.startsWith("```")) {
            int start = json.indexOf('\n');
            int end = json.lastIndexOf("```");
            if (start > 0 && end > start) {
                json = json.substring(start + 1, end).trim();
            }
        }
        int firstObject = json.indexOf('{');
        int lastObject = json.lastIndexOf('}');
        if (firstObject >= 0 && lastObject > firstObject) {
            json = json.substring(firstObject, lastObject + 1);
        }
        return JSON.parseObject(json, WeeklyMenuResponse.class);
    }

    private WeeklyMenuGenerationResult validateAndMap(WeeklyMenuResponse response, LocalDate weekStart) {
        if (response == null || response.days() == null || response.days().size() != DAYS) {
            return WeeklyMenuGenerationResult.failure("INVALID_WEEKLY_MENU", "模型必须返回完整七天菜单");
        }
        List<WeeklyDayPlan> result = new ArrayList<>();
        for (int index = 0; index < DAYS; index++) {
            DayResponse day = response.days().get(index);
            LocalDate expectedDate = weekStart.plusDays(index);
            if (day == null || !expectedDate.toString().equals(day.date())
                    || day.menu() == null || day.menu().isEmpty()) {
                return WeeklyMenuGenerationResult.failure("INVALID_WEEKLY_MENU",
                        "第 " + (index + 1) + " 天的日期或菜单不完整");
            }
            List<MenuItem> menu = new ArrayList<>();
            for (DishResponse dish : day.menu()) {
                if (dish == null || !StringUtils.hasText(dish.name())
                        || dish.ingredients() == null || dish.ingredients().isEmpty()) {
                    return WeeklyMenuGenerationResult.failure("INVALID_WEEKLY_MENU", "菜品或食材信息不完整");
                }
                List<PlannedIngredient> ingredients = new ArrayList<>();
                for (IngredientResponse ingredient : dish.ingredients()) {
                    if (ingredient == null || !StringUtils.hasText(ingredient.name())
                            || ingredient.quantity() == null || ingredient.quantity().signum() <= 0
                            || !StringUtils.hasText(ingredient.unit())) {
                        return WeeklyMenuGenerationResult.failure("INVALID_WEEKLY_MENU", "食材用量不完整");
                    }
                    ingredients.add(new PlannedIngredient(ingredient.name(), ingredient.quantity(), ingredient.unit()));
                }
                MenuItem item = new MenuItem();
                item.setName(dish.name());
                item.setType(StringUtils.hasText(dish.type()) ? dish.type() : "家常菜");
                item.setIngredients(ingredients);
                menu.add(item);
            }
            result.add(new WeeklyDayPlan(expectedDate, menu, null, null));
        }
        return WeeklyMenuGenerationResult.success(result);
    }

    private String prompt(LocalDate weekStart, int peopleCount, BigDecimal budget,
            String dietaryRestrictions, List<PantryItem> pantry) {
        String pantryText = pantry == null || pantry.isEmpty() ? "无已知库存"
                : pantry.stream().map(item -> item.getName() + " " + item.getQuantity())
                        .reduce((left, right) -> left + "、" + right).orElse("无已知库存");
        return """
                请一次性设计连续七天的菜单。
                周一日期：%s
                人数：%d
                一周预算参考：%s 元
                饮食限制：%s
                已有食材（必须优先使用）：%s

                必须返回如下结构的 JSON（只允许这一种结构，不要输出其它文字、不要使用 Markdown）：
                {
                  "days": [
                    {
                      "date": "%s",
                      "menu": [
                        {
                          "name": "菜名",
                          "type": "荤菜",
                          "ingredients": [
                            {"name": "食材一", "quantity": 200, "unit": "克"},
                            {"name": "食材二", "quantity": 1.5, "unit": "毫升"}
                          ]
                        }
                      ]
                    }
                  ]
                }

                严格要求：
                1. days 必须恰好有 7 项，date 严格使用 YYYY-MM-DD 格式、月日必须补零
                   （如 2026-08-03，不要写成 2026-8-3），日期从 %s 开始连续递增。
                2. 每天设计 2 至 4 道适合发布到小红书的家常菜，七天尽量不重复。
                3. 每道菜的 ingredients 至少 2 项，quantity 必须是正数，unit 使用 克、毫升或个。
                4. 预算只用于控制菜品档次，不计算价格、热量和营养，不输出采购清单。
                5. 不要解释，不要调用工具，只返回上面结构的 JSON。
                6. “已有食材”是硬约束：七天菜单必须优先使用库存食材，库存中的主要食材
                   （如鸡胸肉、西兰花、白菜等）应至少出现在一道菜中，不得生成完全脱离库存的菜单；
                   只有“无已知库存”时才完全自由设计。
                """.formatted(weekStart, peopleCount, budget,
                StringUtils.hasText(dietaryRestrictions) ? dietaryRestrictions : "无", pantryText,
                weekStart, weekStart);
    }

    /** 库存主料：数量数值 >= 100 的库存项（如 1400g 鸡胸肉）；返回七天菜单中完全未使用的项。 */
    private List<String> unusedMajorPantryItems(List<PantryItem> pantry, List<WeeklyDayPlan> days) {
        List<String> usedIngredients = days.stream()
                .flatMap(day -> day.menu().stream())
                .flatMap(menu -> menu.getIngredients().stream())
                .map(PlannedIngredient::name)
                .filter(StringUtils::hasText)
                .toList();
        List<String> unused = new ArrayList<>();
        for (PantryItem item : pantry) {
            String name = item.getName();
            if (!StringUtils.hasText(name) || !isMajorQuantity(item.getQuantity())) {
                continue;
            }
            boolean found = usedIngredients.stream().anyMatch(ingredient ->
                    ingredient.contains(name) || name.contains(ingredient));
            if (!found) {
                unused.add(name + " " + item.getQuantity());
            }
        }
        return unused;
    }

    /** 数量字符串（如 "1400g"、"4个"）的数值部分 >= 100 视为库存主料。 */
    private boolean isMajorQuantity(String quantity) {
        if (!StringUtils.hasText(quantity)) {
            return false;
        }
        String value = quantity.trim();
        if (value.contains("份")) {
            return true;
        }
        Matcher matcher = Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(value);
        if (!matcher.find()) {
            return false;
        }
        try {
            return Double.parseDouble(matcher.group(1)) >= 100;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    /** 带库存强制的修复提示：在基础提示词后追加一次修正说明，最多调用一次。 */
    private String promptWithPantryRepair(LocalDate weekStart, int peopleCount, BigDecimal budget,
            String dietaryRestrictions, List<PantryItem> pantry, List<String> unused) {
        return prompt(weekStart, peopleCount, budget, dietaryRestrictions, pantry)
                + "\n\n重要修正：上一次生成的七天菜单没有使用库存食材 " + String.join("、", unused)
                + "。请重新设计，必须把这些库存食材安排进菜单（作为主料或配料），其余要求不变。";
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }

    /**
     * 模型暂时超时或服务不可用时的确定性降级菜单。
     * 这里只生成菜单数据，不调用营养、采购或晚餐规划服务，保证发布链路仍可继续。
     */
    private WeeklyMenuGenerationResult fallbackMenu(LocalDate weekStart, int peopleCount,
            String dietaryRestrictions) {
        if (weekStart == null || peopleCount <= 0) {
            return WeeklyMenuGenerationResult.failure("WEEKLY_MENU_MODEL_ERROR", "七天菜单生成失败");
        }
        List<WeeklyDayPlan> days = List.of(
                fallbackDay(weekStart, peopleCount,
                        dish("番茄炒蛋", "家常菜", ingredient("鸡蛋", 2, "个"), ingredient("番茄", 200, "克")),
                        dish("蒜蓉西兰花", "配菜", ingredient("西兰花", 200, "克"), ingredient("蒜", 8, "克"))),
                fallbackDay(weekStart.plusDays(1), peopleCount,
                        dish("香煎鸡胸肉", "主菜", ingredient("鸡胸肉", 180, "克"), ingredient("橄榄油", 5, "毫升")),
                        dish("清炒白菜", "配菜", ingredient("白菜", 250, "克"), ingredient("食用油", 5, "毫升"))),
                fallbackDay(weekStart.plusDays(2), peopleCount,
                        dish("家常豆腐", "主菜", ingredient("豆腐", 250, "克"), ingredient("香菇", 60, "克")),
                        dish("胡萝卜炒鸡蛋", "配菜", ingredient("胡萝卜", 120, "克"), ingredient("鸡蛋", 2, "个"))),
                fallbackDay(weekStart.plusDays(3), peopleCount,
                        dish("清蒸鱼", "主菜", ingredient("鱼肉", 200, "克"), ingredient("生姜", 8, "克")),
                        dish("蒜香生菜", "配菜", ingredient("生菜", 220, "克"), ingredient("蒜", 6, "克"))),
                fallbackDay(weekStart.plusDays(4), peopleCount,
                        dish("土豆炖鸡", "主菜", ingredient("鸡腿肉", 200, "克"), ingredient("土豆", 180, "克")),
                        dish("番茄豆腐汤", "汤品", ingredient("番茄", 150, "克"), ingredient("豆腐", 120, "克"))),
                fallbackDay(weekStart.plusDays(5), peopleCount,
                        dish("虾仁蒸蛋", "主菜", ingredient("虾仁", 120, "克"), ingredient("鸡蛋", 2, "个")),
                        dish("清炒西葫芦", "配菜", ingredient("西葫芦", 220, "克"), ingredient("食用油", 5, "毫升"))),
                fallbackDay(weekStart.plusDays(6), peopleCount,
                        dish("香菇鸡肉", "主菜", ingredient("鸡肉", 180, "克"), ingredient("香菇", 80, "克")),
                        dish("凉拌黄瓜", "配菜", ingredient("黄瓜", 200, "克"), ingredient("芝麻油", 3, "毫升")))
        );
        log.warn("流程=周计划 步骤=本地降级菜单完成 天数={} 人数={} 饮食限制={}",
                days.size(), peopleCount, StringUtils.hasText(dietaryRestrictions) ? dietaryRestrictions : "无");
        return WeeklyMenuGenerationResult.success(days);
    }

    private WeeklyDayPlan fallbackDay(LocalDate date, int peopleCount, DishTemplate... templates) {
        List<MenuItem> menu = new ArrayList<>();
        for (DishTemplate template : templates) {
            MenuItem item = new MenuItem();
            item.setName(template.name());
            item.setType(template.type());
            item.setIngredients(template.ingredients().stream()
                    .map(value -> new PlannedIngredient(value.name(),
                            value.quantity().multiply(BigDecimal.valueOf(peopleCount)), value.unit()))
                    .toList());
            menu.add(item);
        }
        return new WeeklyDayPlan(date, menu, null, null);
    }

    private DishTemplate dish(String name, String type, IngredientTemplate... ingredients) {
        return new DishTemplate(name, type, List.of(ingredients));
    }

    private IngredientTemplate ingredient(String name, double quantity, String unit) {
        return new IngredientTemplate(name, BigDecimal.valueOf(quantity), unit);
    }

    private Throwable rootCause(Throwable exception) {
        Throwable current = exception;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    /** 只记录有限长度的模型异常信息，并屏蔽常见密钥字段。 */
    private String safeReason(Throwable exception) {
        String message = rootCause(exception).getMessage();
        if (!StringUtils.hasText(message)) {
            return "无详细原因";
        }
        String sanitized = message.replaceAll("(?i)(api[-_ ]?key|authorization|bearer)\\s*[:=]\\s*[^\\s,;]+",
                "$1=[REDACTED]");
        return sanitized.length() <= 180 ? sanitized : sanitized.substring(0, 180) + "...";
    }

    /** 模型原始返回只保留首尾，避免超长 JSON 刷屏。 */
    private String summarizeRaw(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "(空)";
        }
        String text = raw.trim();
        if (text.length() <= 1200) {
            return text;
        }
        return text.substring(0, 600) + "\n...[中间省略 " + (text.length() - 1200) + " 字符]...\n"
                + text.substring(text.length() - 600);
    }

    private record IngredientTemplate(String name, BigDecimal quantity, String unit) {
    }

    private record DishTemplate(String name, String type, List<IngredientTemplate> ingredients) {
    }

    public record WeeklyMenuResponse(List<DayResponse> days) {
    }

    public record DayResponse(String date, List<DishResponse> menu) {
    }

    public record DishResponse(String name, String type, List<IngredientResponse> ingredients) {
    }

    public record IngredientResponse(String name, BigDecimal quantity, String unit) {
    }
}
