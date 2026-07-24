package com.example.ilinkbot.service.recipe;

import com.example.ilinkbot.db.repository.RecipeTemplateRepository;
import com.example.ilinkbot.db.repository.RecipeTemplateRepository.RecipeTemplate;
import com.example.ilinkbot.model.recipe.MenuItem;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.PlannedIngredient;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.RecipeResponse;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
@Slf4j
public class RecipeService {
    private static final Pattern DISH_COUNTS = Pattern.compile("([0-9一二两三])\\s*荤\\s*([0-9一二两三])\\s*素");

    private final ChatClient chatClient;
    private final RecipeTemplateRepository templateRepository;

    public RecipeService(ChatModel chatModel, RecipeTemplateRepository templateRepository) {
        this.chatClient = ChatClient.builder(chatModel)
                .defaultSystem("你只生成结构化计划菜单，不调用工具。每项食材必须提供name、正数quantity和明确unit。")
                .build();
        this.templateRepository = templateRepository;
    }

    public RecipePlanResult generate(UserRecipeRequest request, List<PantryItem> pantry, String feedback) {
        if (request == null || request.getPeopleCount() == null || request.getPeopleCount() <= 0) {
            return RecipePlanResult.failure("INSUFFICIENT_DATA", "缺少明确用餐人数");
        }
        try {
            Optional<RecipePlanResult> local = generateFromCatalog(request, pantry);
            if (local.isPresent()) {
                log.info("流程=晚餐规划 步骤=本地菜谱命中 数据源=DATABASE 菜品数={} 人数={} 调整={}",
                        local.get().menu().size(), request.getPeopleCount(), StringUtils.hasText(feedback));
                return local.get();
            }
            log.info("流程=晚餐规划 步骤=本地菜谱未命中 进入模型兜底=true 调整={}",
                    StringUtils.hasText(feedback));
        } catch (RuntimeException exception) {
            log.warn("流程=晚餐规划 步骤=本地菜谱查询失败 进入模型兜底=true exceptionType={}",
                    exception.getClass().getSimpleName());
            log.debug("本地菜谱查询异常详情", exception);
        }
        long startedAt = System.nanoTime();
        log.info("流程=晚餐规划 步骤=请求菜单模型 人数={} 有预算={} 库存项数={} 调整={}",
                request.getPeopleCount(), request.getBudget() != null, pantry == null ? 0 : pantry.size(), feedback != null);
        try {
            RecipePlanResult result = validate(
                    chatClient.prompt().user(prompt(request, pantry, feedback)).call().entity(RecipeResponse.class));
            log.info("流程=晚餐规划 步骤=菜单模型完成 成功={} 菜品数={} errorCode={} 耗时={}ms",
                    result.success(), result.menu().size(), result.errorCode(),
                    (System.nanoTime() - startedAt) / 1_000_000);
            return result;
        } catch (RuntimeException exception) {
            log.warn("流程=晚餐规划 步骤=菜单模型失败 exceptionType={} 耗时={}ms",
                    exception.getClass().getSimpleName(), (System.nanoTime() - startedAt) / 1_000_000);
            log.debug("菜单模型异常详情", exception);
            return RecipePlanResult.failure("RECIPE_MODEL_ERROR", "菜单生成失败");
        }
    }

    public String generateInstructions(RecipePlanResult plan) {
        if (plan == null || !plan.success() || plan.menu() == null || plan.menu().isEmpty()) {
            return "没有可用于生成制作步骤的菜单。";
        }
        try {
            Map<String, RecipeTemplate> templates = templateRepository.findEnabled().stream()
                    .collect(Collectors.toMap(RecipeTemplate::name, Function.identity()));
            boolean allLocal = plan.menu().stream().allMatch(item -> {
                RecipeTemplate template = templates.get(item.getName());
                return template != null && StringUtils.hasText(template.instructions());
            });
            if (allLocal) {
                StringBuilder result = new StringBuilder("详细制作步骤\n");
                for (int index = 0; index < plan.menu().size(); index++) {
                    MenuItem item = plan.menu().get(index);
                    RecipeTemplate template = templates.get(item.getName());
                    result.append("\n").append(index + 1).append(". ").append(item.getName()).append("\n")
                            .append("食材：").append(item.getIngredients().stream()
                                    .map(ingredient -> ingredient.name()
                                            + ingredient.quantity().stripTrailingZeros().toPlainString()
                                            + ingredient.unit())
                                    .collect(Collectors.joining("、")))
                            .append("\n制作步骤：\n")
                            .append(template.instructions().replace("\\n", "\n")).append("\n");
                }
                log.info("流程=晚餐规划 步骤=生成制作步骤 数据源=DATABASE 菜品数={}", plan.menu().size());
                return result.toString().trim();
            }
        } catch (RuntimeException exception) {
            log.warn("流程=晚餐规划 步骤=本地制作步骤查询失败 进入模型兜底=true exceptionType={}",
                    exception.getClass().getSimpleName());
            log.debug("本地制作步骤查询异常详情", exception);
        }

        long startedAt = System.nanoTime();
        log.info("流程=晚餐规划 步骤=请求制作步骤模型 菜品数={}", plan.menu().size());
        try {
            String result = chatClient.prompt().user(instructionPrompt(plan)).call().content();
            if (!StringUtils.hasText(result)) return "制作步骤生成失败，请稍后重试。";
            log.info("流程=晚餐规划 步骤=制作步骤模型完成 输出字符数={} 耗时={}ms",
                    result.length(), (System.nanoTime() - startedAt) / 1_000_000);
            return result.trim();
        } catch (RuntimeException exception) {
            log.warn("流程=晚餐规划 步骤=制作步骤模型失败 exceptionType={} 耗时={}ms",
                    exception.getClass().getSimpleName(), (System.nanoTime() - startedAt) / 1_000_000);
            log.debug("制作步骤模型异常详情", exception);
            return "制作步骤生成失败，请稍后重试。";
        }
    }

    private Optional<RecipePlanResult> generateFromCatalog(UserRecipeRequest request, List<PantryItem> pantry) {
        DishCounts counts = dishCounts(request.getDishRequirement());
        if (counts == null) return Optional.empty();
        Set<String> pantryNames = pantryNames(pantry);
        boolean avoidSpicy = StringUtils.hasText(request.getAvoidFood()) && request.getAvoidFood().contains("辣");
        Set<String> excludedDishNames = request.getExcludedDishNames() == null
                ? Set.of() : Set.copyOf(request.getExcludedDishNames());
        List<RecipeTemplate> candidates = templateRepository.findEnabled().stream()
                .filter(template -> !avoidSpicy || !template.spicy())
                .filter(template -> !excludedDishNames.contains(template.name()))
                .sorted(Comparator.<RecipeTemplate>comparingInt(template -> pantryScore(template, pantryNames))
                        .reversed()
                        .thenComparingInt(RecipeTemplate::costTier)
                        .thenComparingLong(RecipeTemplate::id))
                .toList();
        List<RecipeTemplate> selected = new ArrayList<>();
        select(candidates, "MEAT", counts.meat(), selected);
        select(candidates, "VEGETABLE", counts.vegetable(), selected);
        if (selected.size() != counts.meat() + counts.vegetable()) return Optional.empty();

        List<MenuItem> menu = selected.stream().map(template -> menuItem(template, request.getPeopleCount())).toList();
        List<String> missing = selected.stream().flatMap(template -> template.ingredients().stream())
                .filter(ingredient -> !ingredient.pantryStaple())
                .map(RecipeTemplateRepository.RecipeIngredient::name)
                .filter(name -> !pantryNames.contains(name))
                .distinct().toList();
        return Optional.of(RecipePlanResult.success(menu, missing));
    }

    private void select(List<RecipeTemplate> candidates, String type, int count, List<RecipeTemplate> selected) {
        candidates.stream().filter(template -> type.equals(template.dishType()))
                .limit(count).forEach(selected::add);
    }

    private MenuItem menuItem(RecipeTemplate template, int peopleCount) {
        MenuItem item = new MenuItem();
        item.setName(template.name());
        item.setType("MEAT".equals(template.dishType()) ? "荤菜" : "素菜");
        BigDecimal people = BigDecimal.valueOf(peopleCount);
        item.setIngredients(template.ingredients().stream()
                .map(ingredient -> new PlannedIngredient(ingredient.name(),
                        ingredient.quantityPerPerson().multiply(people).stripTrailingZeros(), ingredient.unit()))
                .toList());
        return item;
    }

    private int pantryScore(RecipeTemplate template, Set<String> pantryNames) {
        return (int) template.ingredients().stream().filter(ingredient -> !ingredient.pantryStaple())
                .map(RecipeTemplateRepository.RecipeIngredient::name)
                .filter(pantryNames::contains).count();
    }

    private Set<String> pantryNames(List<PantryItem> pantry) {
        Set<String> names = new HashSet<>();
        if (pantry == null) return names;
        pantry.stream().filter(item -> item != null && StringUtils.hasText(item.getName()))
                .map(item -> item.getName().trim()).forEach(names::add);
        return names;
    }

    private DishCounts dishCounts(String requirement) {
        if (!StringUtils.hasText(requirement)) return null;
        Matcher matcher = DISH_COUNTS.matcher(requirement);
        if (!matcher.find()) return null;
        int meat = number(matcher.group(1));
        int vegetable = number(matcher.group(2));
        return meat > 0 && vegetable > 0 ? new DishCounts(meat, vegetable) : null;
    }

    private int number(String value) {
        return switch (value) {
            case "一" -> 1;
            case "二", "两" -> 2;
            case "三" -> 3;
            default -> Integer.parseInt(value);
        };
    }

    private RecipePlanResult validate(RecipeResponse response) {
        if (response == null || response.getMenu() == null || response.getMenu().isEmpty()) {
            return RecipePlanResult.failure("INVALID_RECIPE_RESULT", "菜单为空");
        }
        for (MenuItem item : response.getMenu()) {
            if (item == null || !StringUtils.hasText(item.getName())
                    || item.getIngredients() == null || item.getIngredients().isEmpty()) {
                return RecipePlanResult.failure("INVALID_RECIPE_RESULT", "菜品缺少名称或食材");
            }
            for (PlannedIngredient ingredient : item.getIngredients()) {
                if (ingredient == null || !StringUtils.hasText(ingredient.name())
                        || ingredient.quantity() == null || ingredient.quantity().signum() <= 0
                        || !StringUtils.hasText(ingredient.unit())) {
                    return RecipePlanResult.failure("INVALID_RECIPE_RESULT", "菜单食材必须包含有效名称、数量和单位");
                }
            }
        }
        return RecipePlanResult.success(response.getMenu(), response.getMissingIngredients());
    }

    private String prompt(UserRecipeRequest request, List<PantryItem> pantry, String feedback) {
        return """
                请生成结构化计划菜单：
                人数：%s
                预算：%s
                口味：%s
                忌口：%s
                菜品要求：%s
                当前库存：%s
                调整反馈：%s

                肉类、鱼类、蔬菜和主食必须使用g；液体调味品使用ml；鸡蛋等天然按件食材可使用“个”。
                不要使用“条、块、碗、份”等无法确定换算的计数单位。
                禁止使用“适量、一点、少许、一碗”等模糊数量。
                """.formatted(request.getPeopleCount(), request.getBudget(), request.getTaste(),
                request.getAvoidFood(), request.getDishRequirement(), pantry == null ? List.of() : pantry,
                feedback == null ? "无" : feedback);
    }

    private String instructionPrompt(RecipePlanResult plan) {
        return """
                请根据以下已经确认的菜单生成中文制作步骤。不得修改菜名、食材数量或凭空增加主要食材。
                每道菜分别给出备料、烹饪顺序和判断熟度的简洁步骤，并提醒生肉和鱼类必须彻底加热。
                菜单：%s
                """.formatted(plan.menu());
    }

    private record DishCounts(int meat, int vegetable) {}
}
