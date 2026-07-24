package com.example.ilinkbot.model.grocery;

import java.math.BigDecimal;

/** 一项需要购买的食材；估价前价格及来源字段可以为空。 */
public record ShoppingItem(
        String name,
        BigDecimal quantity,
        String unit,
        BigDecimal estimatedPrice,
        String priceSource,
        String priceConfidence
) {

    public static ShoppingItem unpriced(String name, BigDecimal quantity, String unit) {
        return new ShoppingItem(name, quantity, unit, null, null, null);
    }

    public ShoppingItem withEstimatedPrice(BigDecimal price, GroceryPriceQuote quote) {
        return new ShoppingItem(
                name, quantity, unit, price,
                quote.source().name(), quote.confidence()
        );
    }
}
