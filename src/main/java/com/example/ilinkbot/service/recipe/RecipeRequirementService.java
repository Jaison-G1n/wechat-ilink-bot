package com.example.ilinkbot.service.recipe;

import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Slf4j
@Service
public class RecipeRequirementService {

    private static final Pattern PEOPLE = Pattern.compile("([0-9一二两三四五六七八九十]+)\\s*(?:个)?人");
    private static final Pattern BUDGET = Pattern.compile("预算\\s*([0-9]+(?:\\.[0-9]+)?)\\s*(?:元|块)?");
    private static final Pattern PANTRY = Pattern.compile("冰箱(?:里|中)?(?:有|还有)?([^。；\\n]+)");
    private static final Pattern QUANTITY = Pattern.compile(
            "^(半|[0-9]+(?:\\.[0-9]+)?)(个|颗|只|枚|片|盒|袋|根|g|kg|克|千克|毫升|ml|升|l)(.+)$",
            Pattern.CASE_INSENSITIVE);

    private final ChatClient chatClient;

    public RecipeRequirementService(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    public UserRecipeRequest parse(String message) {
        long startedAt = System.nanoTime();
        log.info("流程=晚餐规划 步骤=解析需求 输入字符数={}", message == null ? 0 : message.length());
        UserRecipeRequest local = parseLocal(message);
        if (local.getPeopleCount() != null) {
            logCompleted(local, "LOCAL", startedAt);
            return local;
        }

        try {
            UserRecipeRequest model = chatClient.prompt().user(prompt(message)).call().entity(UserRecipeRequest.class);
            UserRecipeRequest merged = merge(local, model);
            logCompleted(merged, "MODEL", startedAt);
            return merged;
        } catch (RuntimeException exception) {
            log.warn("流程=晚餐规划 步骤=需求模型解析失败 使用本地部分结果=true exceptionType={} 耗时={}ms",
                    exception.getClass().getSimpleName(), elapsedMillis(startedAt));
            log.debug("晚餐需求模型解析异常详情", exception);
            return local;
        }
    }

    private UserRecipeRequest parseLocal(String message) {
        UserRecipeRequest request = new UserRecipeRequest();
        if (!StringUtils.hasText(message)) return request;

        Matcher people = PEOPLE.matcher(message);
        if (people.find()) request.setPeopleCount(chineseNumber(people.group(1)));
        Matcher budget = BUDGET.matcher(message);
        if (budget.find()) request.setBudget(Double.valueOf(budget.group(1)));

        if (message.contains("不吃辣")) request.setAvoidFood("不吃辣");
        else if (message.contains("不吃香菜")) request.setAvoidFood("不吃香菜");
        else if (message.contains("素食")) request.setAvoidFood("素食");

        if (message.contains("清淡")) request.setTaste("清淡");
        else if (message.contains("酸甜")) request.setTaste("酸甜");
        else if (message.contains("重口")) request.setTaste("重口");

        request.setDishRequirement(message.trim());
        request.setPantry(parsePantry(message));
        return request;
    }

    private List<PantryItem> parsePantry(String message) {
        Matcher matcher = PANTRY.matcher(message);
        if (!matcher.find()) return List.of();
        List<PantryItem> result = new ArrayList<>();
        for (String raw : matcher.group(1).split("[、,，和及]")) {
            String value = raw.trim();
            if (!StringUtils.hasText(value)) continue;
            PantryItem item = new PantryItem();
            Matcher quantity = QUANTITY.matcher(value);
            if (quantity.matches()) {
                item.setQuantity(("半".equals(quantity.group(1)) ? "0.5" : quantity.group(1)) + quantity.group(2));
                item.setName(quantity.group(3).trim());
            } else {
                item.setName(value.replaceFirst("^(一些|少量|若干)", "").trim());
            }
            if (StringUtils.hasText(item.getName())) result.add(item);
        }
        return List.copyOf(result);
    }

    private UserRecipeRequest merge(UserRecipeRequest local, UserRecipeRequest model) {
        if (model == null) return local;
        if (local.getPeopleCount() == null) local.setPeopleCount(model.getPeopleCount());
        if (local.getBudget() == null) local.setBudget(model.getBudget());
        if (!StringUtils.hasText(local.getTaste())) local.setTaste(model.getTaste());
        if (!StringUtils.hasText(local.getAvoidFood())) local.setAvoidFood(model.getAvoidFood());
        if ((local.getPantry() == null || local.getPantry().isEmpty()) && model.getPantry() != null) {
            local.setPantry(model.getPantry());
        }
        return local;
    }

    private String prompt(String message) {
        return """
                从用户输入中提取做饭需求。人数、预算或库存数量没有明确提供时必须返回null，不得猜测。
                pantry中的每项只包含name和用户明确提供的quantity。
                用户输入：%s
                """.formatted(message == null ? "" : message);
    }

    private Integer chineseNumber(String value) {
        if (value.chars().allMatch(Character::isDigit)) return Integer.valueOf(value);
        if (!value.contains("十")) return digit(value.charAt(0));
        String[] parts = value.split("十", -1);
        int tens = parts[0].isEmpty() ? 1 : digit(parts[0].charAt(0));
        int ones = parts.length < 2 || parts[1].isEmpty() ? 0 : digit(parts[1].charAt(0));
        return tens * 10 + ones;
    }

    private int digit(char value) {
        return switch (value) {
            case '一' -> 1;
            case '二', '两' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '七' -> 7;
            case '八' -> 8;
            case '九' -> 9;
            default -> 0;
        };
    }

    private void logCompleted(UserRecipeRequest request, String parser, long startedAt) {
        log.info("流程=晚餐规划 步骤=需求解析完成 解析器={} 人数={} 有预算={} 本轮库存项数={} 耗时={}ms",
                parser, request.getPeopleCount(), request.getBudget() != null,
                request.getPantry() == null ? 0 : request.getPantry().size(), elapsedMillis(startedAt));
    }

    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
