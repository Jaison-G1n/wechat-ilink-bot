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

    private static final Map<String, GroceryPriceQuote> PRICES = Map.ofEntries(
            Map.entry("猪肉", quote("32", "千克")),
            Map.entry("猪里脊", quote("40", "千克")),
            Map.entry("鸡肉", quote("24", "千克")),
            Map.entry("鸡胸肉", quote("22", "千克")),
            Map.entry("鸡腿肉", quote("26", "千克")),
            Map.entry("鸡翅", quote("56", "千克")),
            Map.entry("牛肉", quote("80", "千克")),
            Map.entry("鲈鱼", quote("36", "千克")),
            Map.entry("鳕鱼", quote("60", "千克")),
            Map.entry("虾", quote("52", "千克")),
            Map.entry("豆腐", quote("8", "千克")),
            Map.entry("香菇", quote("18", "千克")),
            Map.entry("土豆", quote("5", "千克")),
            Map.entry("白菜", quote("4", "千克")),
            Map.entry("西兰花", quote("12", "千克")),
            Map.entry("番茄", quote("8", "千克")),
            Map.entry("黄瓜", quote("7", "千克")),
            Map.entry("胡萝卜", quote("6", "千克")),
            Map.entry("青椒", quote("10", "千克")),
            Map.entry("鸡蛋", quote("0.8", "个")),
            Map.entry("大米", quote("7", "千克"))
    );

    public Optional<GroceryPriceQuote> find(String ingredientName) {
        return Optional.ofNullable(PRICES.get(ingredientName == null ? "" : ingredientName.trim()));
    }

    public Optional<GroceryPriceQuote> find(String ingredientName, String requestedUnit) {
        String name = ingredientName == null ? "" : ingredientName.trim();
        if ("鸡蛋".equals(name) && isMassUnit(requestedUnit)) {
            return Optional.of(quote("16", "千克"));
        }
        return find(name);
    }

    private boolean isMassUnit(String unit) {
        return "g".equalsIgnoreCase(unit) || "克".equals(unit)
                || "kg".equalsIgnoreCase(unit) || "千克".equals(unit) || "公斤".equals(unit);
    }

    private static GroceryPriceQuote quote(String price, String baseUnit) {
        return new GroceryPriceQuote(new BigDecimal(price), baseUnit, PriceSource.LOCAL_PRICE_TABLE, "HIGH");
    }
}
