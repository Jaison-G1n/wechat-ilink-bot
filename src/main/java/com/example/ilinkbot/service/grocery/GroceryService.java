package com.example.ilinkbot.service.grocery;

import com.example.ilinkbot.model.grocery.GroceryCostResult;
import com.example.ilinkbot.model.grocery.Ingredient;
import com.example.ilinkbot.model.grocery.GroceryPriceQuote;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import com.example.ilinkbot.model.grocery.ShoppingListResult;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** 生成缺少食材清单，并使用本地价格表估算采购费用。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GroceryService {

    private static final BigDecimal GRAMS_PER_KILOGRAM = new BigDecimal("1000");
    private static final BigDecimal MILLILITERS_PER_LITER = new BigDecimal("1000");
    private static final Set<String> PANTRY_STAPLES = Set.of(
            "盐", "食盐", "糖", "白糖", "生抽", "老抽", "酱油", "醋", "料酒", "蚝油",
            "食用油", "油", "淀粉", "玉米淀粉", "胡椒粉", "花椒", "葱", "大葱", "姜", "生姜", "蒜", "大蒜");
    /** 常见同义/异体食材名：模型或菜谱可能写“西蓝花”，库存记录为“西兰花”。 */
    private static final Map<String, String> INGREDIENT_SYNONYMS = Map.of(
            "西蓝花", "西兰花",
            "西红柿", "番茄",
            "马铃薯", "土豆",
            "鸡胸", "鸡胸肉");
    private final LocalGroceryPriceCatalog priceCatalog;
    private final GroceryPriceEstimator priceEstimator;

    /** 从菜谱需求中扣除同名且单位兼容的库存。 */
    public ShoppingListResult generateShoppingList(
            List<Ingredient> requiredIngredients,
            List<Ingredient> availableIngredients
    ) {
        if (requiredIngredients == null || requiredIngredients.isEmpty()) {
            return ShoppingListResult.failure("菜谱没有提供所需食材，无法生成采购清单");
        }
        List<String> warnings = new ArrayList<>();
        try {
            Map<String, List<Ingredient>> stocks = groupValidIngredients(availableIngredients, warnings);
            List<ShoppingItem> items = new ArrayList<>();
            int skippedStaples = 0;
            for (Ingredient required : requiredIngredients) {
                validateIngredient(required, "所需食材");
                if (PANTRY_STAPLES.contains(required.name().trim())) {
                    skippedStaples++;
                    continue;
                }
                BigDecimal missing = calculateMissingQuantity(
                        required, stocks.get(normalizeIngredientName(required.name())), warnings);
                if (missing.signum() > 0) {
                    items.add(ShoppingItem.unpriced(
                            required.name().trim(), missing.stripTrailingZeros(), normalizeUnit(required.unit())));
                }
            }
            if (skippedStaples > 0) warnings.add("基础调味品按家庭常备处理，未计入采购数量和预算。");
            log.info("流程=采购工具 步骤=生成采购清单 需求项数={} 采购项数={} 警告数={}",
                    requiredIngredients.size(), items.size(), warnings.size());
            return ShoppingListResult.success(items, warnings);
        } catch (IllegalArgumentException e) {
            return ShoppingListResult.failure(e.getMessage());
        }
    }

    /** 估算采购总价，并返回是否超过预算。 */
    public GroceryCostResult estimateCost(List<ShoppingItem> shoppingItems, BigDecimal budget) {
        if (budget == null || budget.signum() < 0) {
            return GroceryCostResult.failure("预算必须是大于或等于 0 的金额");
        }
        if (shoppingItems == null) {
            return GroceryCostResult.failure("采购清单不能为空");
        }
        BigDecimal total = BigDecimal.ZERO;
        List<ShoppingItem> pricedItems = new ArrayList<>();
        List<String> unknownNames = new ArrayList<>();
        try {
            for (ShoppingItem item : shoppingItems) {
                validateShoppingItem(item);
                var quote = priceCatalog.find(item.name(), normalizeUnit(item.unit()))
                        .or(() -> priceEstimator.estimate(item.name().trim(), normalizeUnit(item.unit())));
                if (quote.isEmpty()) {
                    unknownNames.add(item.name().trim());
                    pricedItems.add(item);
                    continue;
                }
                BigDecimal price = calculatePrice(item, quote.get());
                total = total.add(price);
                pricedItems.add(item.withEstimatedPrice(price, quote.get()));
            }
            total = money(total);
            BigDecimal normalizedBudget = money(budget);
            log.info("流程=采购工具 步骤=计算采购价格 采购项数={} 已知总价={} 未知价格项数={} 预算={}",
                    shoppingItems.size(), total, unknownNames.size(), normalizedBudget);
            return unknownNames.isEmpty()
                    ? GroceryCostResult.success(total, normalizedBudget, pricedItems)
                    : GroceryCostResult.incomplete(total, normalizedBudget, pricedItems, unknownNames);
        } catch (IllegalArgumentException e) {
            return GroceryCostResult.failure(e.getMessage());
        }
    }

    /** 整理有效库存；无效库存记录为警告，不阻断其他食材。 */
    private Map<String, List<Ingredient>> groupValidIngredients(
            List<Ingredient> ingredients,
            List<String> warnings
    ) {
        Map<String, List<Ingredient>> grouped = new LinkedHashMap<>();
        if (ingredients == null) {
            return grouped;
        }
        for (Ingredient ingredient : ingredients) {
            try {
                validateIngredient(ingredient, "库存");
                grouped.computeIfAbsent(normalizeIngredientName(ingredient.name()),
                        ignored -> new ArrayList<>()).add(ingredient);
            } catch (IllegalArgumentException e) {
                warnings.add(e.getMessage());
            }
        }
        return grouped;
    }

    /** 扣除同名且计量类型兼容的库存。 */
    private BigDecimal calculateMissingQuantity(
            Ingredient required,
            List<Ingredient> available,
            List<String> warnings
    ) {
        BigDecimal requiredBase = toBase(required.quantity(), required.unit());
        BigDecimal availableBase = BigDecimal.ZERO;
        boolean hasStock = available != null && !available.isEmpty();
        if (available != null) {
            for (Ingredient stock : available) {
                if (sameUnitType(required.unit(), stock.unit())) {
                    availableBase = availableBase.add(toBase(stock.quantity(), stock.unit()));
                }
            }
        }
        // 有库存但单位无法换算（如需求 150 克鸡蛋、库存 6 个鸡蛋）：
        // 不猜测换算，默认按库存优先、不重复采购，并明确提示用户核对。
        if (hasStock && availableBase.signum() == 0) {
            warnings.add("库存已有" + required.name().trim()
                    + "（单位与需求无法直接换算），未计入采购清单；若库存不足请说明补充。");
            return BigDecimal.ZERO;
        }
        return fromBase(requiredBase.subtract(availableBase).max(BigDecimal.ZERO), required.unit());
    }

    /** 按价格表计价单位换算数量并计算价格。 */
    private BigDecimal calculatePrice(ShoppingItem item, GroceryPriceQuote quote) {
        if (!sameUnitType(item.unit(), quote.baseUnit())) {
            throw new IllegalArgumentException(item.name() + "的采购单位与价格表计价单位无法换算");
        }
        BigDecimal ratio = toBase(item.quantity(), item.unit())
                .divide(toBase(BigDecimal.ONE, quote.baseUnit()), 8, RoundingMode.HALF_UP);
        return money(ratio.multiply(quote.unitPrice()));
    }

    private void validateIngredient(Ingredient ingredient, String source) {
        if (ingredient == null || !StringUtils.hasText(ingredient.name())) {
            throw new IllegalArgumentException(source + "包含没有名称的食材");
        }
        if (ingredient.quantity() == null || ingredient.quantity().signum() < 0) {
            throw new IllegalArgumentException(ingredient.name() + "的数量不能为负数或空");
        }
        if (!StringUtils.hasText(ingredient.unit()) || unitType(ingredient.unit()) == UnitType.UNKNOWN) {
            throw new IllegalArgumentException(ingredient.name() + "使用了不支持的单位：" + ingredient.unit());
        }
    }

    private void validateShoppingItem(ShoppingItem item) {
        if (item == null) {
            throw new IllegalArgumentException("采购清单中存在空项目");
        }
        validateIngredient(new Ingredient(item.name(), item.quantity(), item.unit()), "采购清单");
    }

    /** 质量统一换算为克，计数单位保留原数量。 */
    private BigDecimal toBase(BigDecimal quantity, String unit) {
        String normalized = normalizeUnit(unit);
        if (isVolumeUnit(normalized)) {
            return isLiterUnit(normalized) ? quantity.multiply(MILLILITERS_PER_LITER) : quantity;
        }
        return switch (normalized) {
            case "千克" -> quantity.multiply(GRAMS_PER_KILOGRAM);
            case "克", "个" -> quantity;
            default -> throw new IllegalArgumentException("不支持的食材单位：" + unit);
        };
    }

    private BigDecimal fromBase(BigDecimal quantity, String targetUnit) {
        String normalized = normalizeUnit(targetUnit);
        if (isVolumeUnit(normalized)) {
            return isLiterUnit(normalized)
                    ? quantity.divide(MILLILITERS_PER_LITER, 6, RoundingMode.HALF_UP)
                    : quantity;
        }
        return "千克".equals(normalized)
                ? quantity.divide(GRAMS_PER_KILOGRAM, 6, RoundingMode.HALF_UP) : quantity;
    }

    private boolean sameUnitType(String first, String second) {
        return unitType(first) == unitType(second) && unitType(first) != UnitType.UNKNOWN;
    }

    private UnitType unitType(String unit) {
        if (isVolumeUnit(normalizeUnit(unit))) {
            return UnitType.VOLUME;
        }
        return switch (normalizeUnit(unit)) {
            case "克", "千克" -> UnitType.MASS;
            case "个" -> UnitType.COUNT;
            default -> UnitType.UNKNOWN;
        };
    }

    private boolean isVolumeUnit(String unit) {
        return "ml".equalsIgnoreCase(unit) || "毫升".equals(unit)
                || "l".equalsIgnoreCase(unit) || "升".equals(unit);
    }

    private boolean isLiterUnit(String unit) {
        return "l".equalsIgnoreCase(unit) || "升".equals(unit);
    }

    /** 兼容大模型可能生成的常见中文和英文单位。 */
    private String normalizeUnit(String unit) {
        if (unit == null) {
            return "";
        }
        return switch (unit.trim().toLowerCase(Locale.ROOT)) {
            case "g", "克" -> "克";
            case "kg", "千克", "公斤" -> "千克";
            case "个", "只", "枚", "颗" -> "个";
            default -> unit.trim();
        };
    }

    /** 归一化食材名：去空白 + 同义词统一，保证库存与需求的扣减匹配。 */
    private String normalizeIngredientName(String name) {
        String trimmed = name == null ? "" : name.trim();
        return INGREDIENT_SYNONYMS.getOrDefault(trimmed, trimmed);
    }

    private BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private enum UnitType { MASS, VOLUME, COUNT, UNKNOWN }
}
