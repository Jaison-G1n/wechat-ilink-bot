package com.example.ilinkbot.model.grocery;

import java.math.BigDecimal;
import java.util.List;

/** 采购估价工具的结构化返回结果。 */
public record GroceryCostResult(
        boolean success,
        BigDecimal estimatedTotal,
        BigDecimal budget,
        boolean withinBudget,
        BigDecimal overBudgetAmount,
        String currency,
        List<ShoppingItem> shoppingItems,
        List<String> unknownPriceIngredients,
        String message
) {
    public static GroceryCostResult success(BigDecimal total, BigDecimal budget, List<ShoppingItem> items) {
        boolean withinBudget = total.compareTo(budget) <= 0;
        BigDecimal overBudget = withinBudget ? BigDecimal.ZERO.setScale(2) : total.subtract(budget);
        return new GroceryCostResult(true, total, budget, withinBudget, overBudget, "CNY",
                List.copyOf(items), List.of(),
                withinBudget ? "采购价格在预算内" : "采购价格超过预算，请调整菜单后重新估价");
    }

    public static GroceryCostResult incomplete(
            BigDecimal knownTotal, BigDecimal budget, List<ShoppingItem> items, List<String> unknownNames) {
        return new GroceryCostResult(false, knownTotal, budget, false, BigDecimal.ZERO.setScale(2), "CNY",
                List.copyOf(items), List.copyOf(unknownNames),
                "部分食材没有本地价格，当前总价不完整，不能判断是否超预算");
    }

    public static GroceryCostResult failure(String message) {
        return new GroceryCostResult(false, BigDecimal.ZERO, BigDecimal.ZERO, false, BigDecimal.ZERO,
                "CNY", List.of(), List.of(), message);
    }
}
