package com.example.ilinkbot.model.grocery;

import java.util.List;

/** 生成采购清单工具的结构化返回结果。 */
public record ShoppingListResult(
        boolean success,
        List<ShoppingItem> shoppingItems,
        List<String> warnings,
        String message
) {
    public static ShoppingListResult success(List<ShoppingItem> items, List<String> warnings) {
        return new ShoppingListResult(true, List.copyOf(items), List.copyOf(warnings), "采购清单生成成功");
    }

    public static ShoppingListResult failure(String message) {
        return new ShoppingListResult(false, List.of(), List.of(), message);
    }
}
