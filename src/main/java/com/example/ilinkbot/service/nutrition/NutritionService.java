package com.example.ilinkbot.service.nutrition;

import com.example.ilinkbot.client.nutrition.TianapiNutritionClient;
import com.example.ilinkbot.config.NutritionProperties;
import com.example.ilinkbot.exception.TianapiNutritionException;
import com.example.ilinkbot.model.nutrition.FoodNutrition;
import com.example.ilinkbot.model.nutrition.IngredientNutrition;
import com.example.ilinkbot.model.nutrition.MissingWeight;
import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 校验食材克数、查询每百克营养数据并汇总整餐营养。 */
@Service
public class NutritionService {

    private static final int MAX_INGREDIENTS = 20;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final Set<String> WEIGHT_REQUIRED_UNITS = Set.of(
            "个", "碗", "份", "片", "勺", "杯", "盒", "颗", "根", "块", "ml", "毫升"
    );

    private final TianapiNutritionClient client;
    private final NutritionProperties properties;

    /** 注入天聚客户端和营养配置。 */
    public NutritionService(TianapiNutritionClient client, NutritionProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    /** 执行一次无状态营养估算；任何食材缺克数时都不会调用外部 API。 */
    public NutritionResult calculate(NutritionRequest request) {
        NutritionResult requestError = validateRequest(request);
        if (requestError != null) {
            return requestError;
        }

        List<PreparedIngredient> prepared = new ArrayList<>();
        List<MissingWeight> missingWeights = new ArrayList<>();
        for (NutritionIngredient ingredient : request.ingredients()) {
            NutritionResult ingredientError = prepareIngredient(ingredient, prepared, missingWeights);
            if (ingredientError != null) {
                return ingredientError;
            }
        }
        if (!missingWeights.isEmpty()) {
            return NutritionResult.weightRequired(missingWeights);
        }

        String configurationError = properties.validationError();
        if (StringUtils.hasText(configurationError)) {
            return NutritionResult.failure("NUTRITION_CONFIGURATION_ERROR", configurationError);
        }

        try {
            return calculatePrepared(prepared, normalizedServings(request.servings()));
        } catch (TianapiNutritionException exception) {
            return NutritionResult.failure(exception.errorCode(), exception.getMessage());
        } catch (RuntimeException exception) {
            return NutritionResult.failure("CALCULATION_FAILED", "营养计算失败");
        }
    }

    /** 校验请求整体结构、食材数量和份数。 */
    private NutritionResult validateRequest(NutritionRequest request) {
        if (request == null || request.ingredients() == null || request.ingredients().isEmpty()) {
            return NutritionResult.failure("INVALID_ARGUMENT", "ingredients must not be empty");
        }
        if (request.ingredients().size() > MAX_INGREDIENTS) {
            return NutritionResult.failure("INVALID_ARGUMENT", "ingredients must not exceed 20 items");
        }
        if (request.servings() != null && request.servings() <= 0) {
            return NutritionResult.failure("INVALID_QUANTITY", "servings must be greater than 0");
        }
        return null;
    }

    /** 校验单项食材并转换稳定重量单位；份量单位统一加入待追问列表。 */
    private NutritionResult prepareIngredient(
            NutritionIngredient ingredient,
            List<PreparedIngredient> prepared,
            List<MissingWeight> missingWeights
    ) {
        if (ingredient == null || !StringUtils.hasText(ingredient.name()) || ingredient.name().trim().length() > 100) {
            return NutritionResult.failure("INVALID_ARGUMENT", "ingredient name is required and must not exceed 100 characters");
        }
        if (ingredient.quantity() == null || ingredient.quantity().compareTo(BigDecimal.ZERO) <= 0) {
            return NutritionResult.failure("INVALID_QUANTITY", "ingredient quantity must be greater than 0");
        }
        String unit = normalizeUnit(ingredient.unit());
        if (WEIGHT_REQUIRED_UNITS.contains(unit) || unit.isEmpty()) {
            missingWeights.add(new MissingWeight(
                    ingredient.name().trim(), ingredient.quantity(), ingredient.unit()
            ));
            return null;
        }
        BigDecimal grams;
        if ("g".equals(unit) || "克".equals(unit)) {
            grams = ingredient.quantity();
        } else if ("kg".equals(unit) || "千克".equals(unit) || "公斤".equals(unit)) {
            grams = ingredient.quantity().multiply(BigDecimal.valueOf(1000));
        } else {
            return NutritionResult.failure("INVALID_UNIT", "ingredient unit must use g or kg");
        }
        prepared.add(new PreparedIngredient(ingredient.name().trim(), grams));
        return null;
    }

    /** 逐项查询、精确匹配并计算整餐及每人份营养。 */
    private NutritionResult calculatePrepared(List<PreparedIngredient> prepared, int servings) {
        List<IngredientNutrition> ingredientResults = new ArrayList<>();
        BigDecimal calories = BigDecimal.ZERO;
        BigDecimal protein = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carbohydrate = BigDecimal.ZERO;
        BigDecimal fiber = BigDecimal.ZERO;

        for (PreparedIngredient ingredient : prepared) {
            List<FoodNutrition> candidates = client.searchFood(ingredient.name());
            FoodNutrition selected = exactMatch(ingredient.name(), candidates);
            if (selected == null) {
                return candidates.isEmpty()
                        ? NutritionResult.failure("ITEM_NOT_FOUND", "未查询到食材营养数据：" + ingredient.name())
                        : NutritionResult.failure("AMBIGUOUS_FOOD", candidateMessage(ingredient.name(), candidates));
            }
            BigDecimal factor = ingredient.grams().divide(ONE_HUNDRED, 8, RoundingMode.HALF_UP);
            IngredientNutrition calculated = new IngredientNutrition(
                    ingredient.name(), selected.name(), selected.category(), rounded(ingredient.grams()),
                    scaled(selected.calories(), factor), scaled(selected.proteinGrams(), factor),
                    scaled(selected.fatGrams(), factor), scaled(selected.carbohydrateGrams(), factor),
                    scaled(selected.fiberGrams(), factor)
            );
            ingredientResults.add(calculated);
            calories = calories.add(calculated.calories());
            protein = protein.add(calculated.proteinGrams());
            fat = fat.add(calculated.fatGrams());
            carbohydrate = carbohydrate.add(calculated.carbohydrateGrams());
            fiber = fiber.add(calculated.fiberGrams());
        }
        return NutritionResult.success(
                rounded(calories), rounded(protein), rounded(fat), rounded(carbohydrate), rounded(fiber),
                servings, ingredientResults
        );
    }

    /** 只接受名称完全一致的 API 候选，避免把相似食材静默当成目标食材。 */
    private FoodNutrition exactMatch(String requestedName, List<FoodNutrition> candidates) {
        String normalized = normalizeFoodName(requestedName);
        return candidates.stream()
                .filter(candidate -> normalizeFoodName(candidate.name()).equals(normalized))
                .findFirst()
                .orElse(null);
    }

    /** 生成最多五个候选名称，供模型向用户澄清。 */
    private String candidateMessage(String requestedName, List<FoodNutrition> candidates) {
        String choices = candidates.stream()
                .map(FoodNutrition::name)
                .filter(StringUtils::hasText)
                .distinct()
                .limit(5)
                .reduce((left, right) -> left + "、" + right)
                .orElse("无明确候选");
        return "食材名称不够明确：" + requestedName + "；候选：" + choices;
    }

    /** 标准化用于精确匹配的食材名称。 */
    private String normalizeFoodName(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    /** 标准化输入单位。 */
    private String normalizeUnit(String unit) {
        return unit == null ? "" : unit.trim().toLowerCase(Locale.ROOT);
    }

    /** 未提供份数时按一人份处理。 */
    private int normalizedServings(Integer servings) {
        return servings == null ? 1 : servings;
    }

    /** 按实际重量缩放每百克营养值并保留两位小数。 */
    private BigDecimal scaled(BigDecimal perHundredGrams, BigDecimal factor) {
        BigDecimal value = perHundredGrams == null ? BigDecimal.ZERO : perHundredGrams;
        return rounded(value.multiply(factor));
    }

    /** 对输出数值统一保留两位小数。 */
    private BigDecimal rounded(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    /** 已转换为克数、可以查询外部营养数据的内部食材。 */
    private record PreparedIngredient(String name, BigDecimal grams) {
    }
}
