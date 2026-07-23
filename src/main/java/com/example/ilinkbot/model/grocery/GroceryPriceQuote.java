package com.example.ilinkbot.model.grocery;

import java.math.BigDecimal;

/** 一种食材的计价信息以及价格来源。 */
public record GroceryPriceQuote(
        BigDecimal unitPrice,
        String baseUnit,
        PriceSource source,
        String confidence
) {

    /** 区分稳定的本地模拟价格和大模型回退估价。 */
    public enum PriceSource {
        LOCAL_PRICE_TABLE,
        MODEL_ESTIMATE
    }
}
