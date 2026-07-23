package com.example.ilinkbot.service.grocery;

import com.example.ilinkbot.model.grocery.GroceryPriceQuote;
import java.util.Optional;

/** 为本地价格表中不存在的食材提供回退估价。 */
public interface GroceryPriceEstimator {

    Optional<GroceryPriceQuote> estimate(String ingredientName, String requestedUnit);
}
