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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class NutritionService {

    private static final int MAX_INGREDIENTS = 20;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final Set<String> COUNT_UNITS = Set.of(
            "个", "颗", "片", "盒", "瓶", "袋", "根", "只", "枚", "份", "碗", "块", "勺");
    private static final Map<String, FoodNutrition> LOCAL_FOODS = Map.ofEntries(
            local("鸡胸肉", "133", "19.4", "5.0", "2.5", "0"),
            local("鸡蛋", "144", "13.3", "8.8", "2.8", "0"),
            local("番茄", "15", "0.9", "0.2", "3.3", "1.0"),
            local("西兰花", "36", "4.1", "0.6", "4.3", "1.6"),
            local("白菜", "20", "1.5", "0.2", "3.4", "1.0"),
            local("大米", "346", "7.4", "0.8", "77.9", "0.7"),
            local("米饭", "116", "2.6", "0.3", "25.9", "0.3"),
            local("猪肉", "143", "20.3", "6.2", "1.5", "0"),
            local("猪里脊", "155", "20.2", "7.9", "0.7", "0"),
            local("香菇", "26", "2.2", "0.3", "3.3", "3.3"),
            local("鲈鱼", "105", "18.6", "3.4", "0", "0"),
            local("青椒", "22", "1.0", "0.2", "5.4", "1.4"),
            local("花生", "574", "21.7", "48.0", "16.1", "8.0"),
            local("辣椒", "22", "1.0", "0.3", "5.2", "1.6"),
            local("鸡腿肉", "181", "16.0", "13.0", "0", "0"),
            local("青菜", "15", "1.8", "0.2", "2.4", "1.1"),
            local("牛肉", "125", "19.9", "4.2", "2.0", "0"),
            local("豆腐", "84", "6.6", "5.3", "3.4", "0.4"),
            local("土豆", "81", "2.6", "0.2", "17.8", "1.1"),
            local("胡萝卜", "32", "1.0", "0.2", "7.7", "1.1"),
            local("黄瓜", "16", "0.8", "0.2", "2.9", "0.5"),
            local("食用油", "899", "0", "99.9", "0", "0")
    );

    private final TianapiNutritionClient client;
    private final NutritionProperties properties;

    public NutritionService(TianapiNutritionClient client, NutritionProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    public NutritionResult calculate(NutritionRequest request) {
        NutritionResult requestError = validateRequest(request);
        if (requestError != null) return requestError;

        List<PreparedIngredient> prepared = new ArrayList<>();
        List<MissingWeight> missingWeights = new ArrayList<>();
        for (NutritionIngredient ingredient : request.ingredients()) {
            NutritionResult ingredientError = prepareIngredient(ingredient, prepared, missingWeights);
            if (ingredientError != null) return ingredientError;
        }
        if (!missingWeights.isEmpty()) return NutritionResult.weightRequired(missingWeights);
        return calculatePrepared(prepared, request.servings() == null ? 1 : request.servings());
    }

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

    private NutritionResult prepareIngredient(NutritionIngredient ingredient,
            List<PreparedIngredient> prepared, List<MissingWeight> missingWeights) {
        if (ingredient == null || !StringUtils.hasText(ingredient.name()) || ingredient.name().trim().length() > 100) {
            return NutritionResult.failure("INVALID_ARGUMENT", "ingredient name is required and must not exceed 100 characters");
        }
        if (ingredient.quantity() == null || ingredient.quantity().compareTo(BigDecimal.ZERO) <= 0) {
            return NutritionResult.failure("INVALID_QUANTITY", "ingredient quantity must be greater than 0");
        }
        String unit = normalizeUnit(ingredient.unit());
        if (unit.isEmpty() || COUNT_UNITS.contains(unit)) {
            missingWeights.add(new MissingWeight(ingredient.name().trim(), ingredient.quantity(), ingredient.unit()));
            return null;
        }
        BigDecimal grams;
        if (Set.of("g", "克").contains(unit)) {
            grams = ingredient.quantity();
        } else if (Set.of("kg", "千克", "公斤").contains(unit)) {
            grams = ingredient.quantity().multiply(BigDecimal.valueOf(1000));
        } else if (Set.of("ml", "毫升", "l", "升").contains(unit)) {
            return NutritionResult.failure("UNIT_MISMATCH", "体积不能在没有密度数据时换算为重量");
        } else {
            return NutritionResult.failure("INVALID_UNIT", "ingredient unit must use g or kg");
        }
        prepared.add(new PreparedIngredient(ingredient.name().trim(), grams));
        return null;
    }

    private NutritionResult calculatePrepared(List<PreparedIngredient> prepared, int servings) {
        List<IngredientNutrition> known = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        BigDecimal calories = BigDecimal.ZERO;
        BigDecimal protein = BigDecimal.ZERO;
        BigDecimal fat = BigDecimal.ZERO;
        BigDecimal carbohydrate = BigDecimal.ZERO;
        BigDecimal fiber = BigDecimal.ZERO;
        String configurationError = properties.validationError();

        for (PreparedIngredient ingredient : prepared) {
            FoodNutrition food = localFood(ingredient.name()).orElse(null);
            if (food == null && !StringUtils.hasText(configurationError)) {
                try {
                    List<FoodNutrition> candidates = client.searchFood(ingredient.name());
                    food = exactMatch(ingredient.name(), candidates);
                    if (food == null && !candidates.isEmpty()) {
                        warnings.add(candidateMessage(ingredient.name(), candidates));
                    }
                } catch (TianapiNutritionException exception) {
                    warnings.add("外部营养数据暂不可用：" + exception.errorCode());
                } catch (RuntimeException exception) {
                    warnings.add("外部营养数据暂不可用：NUTRITION_API_ERROR");
                }
            } else if (food == null) {
                warnings.add(configurationError);
            }
            if (food == null) {
                unknown.add(ingredient.name());
                continue;
            }

            BigDecimal factor = ingredient.grams().divide(ONE_HUNDRED, 8, RoundingMode.HALF_UP);
            IngredientNutrition item = new IngredientNutrition(ingredient.name(), food.name(), food.category(),
                    rounded(ingredient.grams()), scaled(food.calories(), factor), scaled(food.proteinGrams(), factor),
                    scaled(food.fatGrams(), factor), scaled(food.carbohydrateGrams(), factor),
                    scaled(food.fiberGrams(), factor));
            known.add(item);
            calories = calories.add(item.calories());
            protein = protein.add(item.proteinGrams());
            fat = fat.add(item.fatGrams());
            carbohydrate = carbohydrate.add(item.carbohydrateGrams());
            fiber = fiber.add(item.fiberGrams());
        }

        BigDecimal knownCalories = rounded(calories);
        if (known.isEmpty()) return NutritionResult.unavailable(unknown, warnings);
        if (!unknown.isEmpty()) {
            warnings.add("存在未知食材，整餐总营养不可确定，未知项未按0 kcal处理。");
            return NutritionResult.partial(knownCalories, servings, known, unknown, warnings);
        }
        return NutritionResult.success(knownCalories, rounded(protein), rounded(fat), rounded(carbohydrate),
                rounded(fiber), servings, known);
    }

    private Optional<FoodNutrition> localFood(String name) {
        return Optional.ofNullable(LOCAL_FOODS.get(normalizeFoodName(name)));
    }

    private FoodNutrition exactMatch(String requestedName, List<FoodNutrition> candidates) {
        String normalized = normalizeFoodName(requestedName);
        return candidates.stream().filter(candidate -> normalizeFoodName(candidate.name()).equals(normalized))
                .findFirst().orElse(null);
    }

    private String candidateMessage(String requestedName, List<FoodNutrition> candidates) {
        String choices = candidates.stream().map(FoodNutrition::name).filter(StringUtils::hasText).distinct().limit(5)
                .reduce((left, right) -> left + "、" + right).orElse("无明确候选");
        return "食材名称不够明确：" + requestedName + "；候选：" + choices;
    }

    private String normalizeFoodName(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
    }

    private String normalizeUnit(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private BigDecimal scaled(BigDecimal value, BigDecimal factor) {
        return rounded((value == null ? BigDecimal.ZERO : value).multiply(factor));
    }

    private BigDecimal rounded(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static Map.Entry<String, FoodNutrition> local(String name, String calories, String protein,
            String fat, String carbohydrate, String fiber) {
        return Map.entry(name, new FoodNutrition(name, "本地常见食材", new BigDecimal(calories),
                new BigDecimal(protein), new BigDecimal(fat), new BigDecimal(carbohydrate), new BigDecimal(fiber)));
    }

    private record PreparedIngredient(String name, BigDecimal grams) {}
}
