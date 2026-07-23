package com.example.ilinkbot.service.grocery;

import com.example.ilinkbot.model.grocery.GroceryPriceQuote;
import com.example.ilinkbot.model.grocery.GroceryPriceQuote.PriceSource;
import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 第一版使用的本地模拟价格表，后续可以替换为真实价格接口。 */
@Component
public class LocalGroceryPriceCatalog {

    private static final Map<String, GroceryPriceQuote> PRICES = Map.of(
            "猪肉", quote("60", "千克"),
            "鸡翅", quote("56", "千克"),
            "土豆", quote("5", "千克"),
            "白菜", quote("4", "千克"),
            "番茄", quote("8", "千克"),
            "鸡蛋", quote("0.8", "个"),
            "青椒", quote("2.5", "个")
    );

    public Optional<GroceryPriceQuote> find(String ingredientName) {
        return Optional.ofNullable(PRICES.get(ingredientName == null ? "" : ingredientName.trim()));
    }

    private static GroceryPriceQuote quote(String price, String baseUnit) {
        return new GroceryPriceQuote(new BigDecimal(price), baseUnit, PriceSource.LOCAL_PRICE_TABLE, "HIGH");
    }
}
