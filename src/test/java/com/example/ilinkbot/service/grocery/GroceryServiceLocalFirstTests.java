package com.example.ilinkbot.service.grocery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.example.ilinkbot.model.grocery.Ingredient;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class GroceryServiceLocalFirstTests {

    @Test
    void excludesPantryStaplesAndPricesCommonIngredientsWithoutModelFallback() {
        GroceryPriceEstimator estimator = mock(GroceryPriceEstimator.class);
        GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), estimator);

        var shopping = service.generateShoppingList(List.of(
                new Ingredient("鸡胸肉", new BigDecimal("300"), "g"),
                new Ingredient("食用油", new BigDecimal("20"), "g"),
                new Ingredient("生抽", new BigDecimal("15"), "g"),
                new Ingredient("盐", new BigDecimal("5"), "g")
        ), List.of());
        var cost = service.estimateCost(shopping.shoppingItems(), new BigDecimal("100"));

        assertThat(shopping.success()).isTrue();
        assertThat(shopping.shoppingItems()).extracting("name").containsExactly("鸡胸肉");
        assertThat(shopping.warnings()).anyMatch(value -> value.contains("基础调味品"));
        assertThat(cost.success()).isTrue();
        assertThat(cost.estimatedTotal()).isEqualByComparingTo("6.60");
        verifyNoInteractions(estimator);
    }

    @Test
    void pricesEggsByMassOrCountWithoutGuessingAConversion() {
        GroceryPriceEstimator estimator = mock(GroceryPriceEstimator.class);
        GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), estimator);

        var byMass = service.estimateCost(
                List.of(com.example.ilinkbot.model.grocery.ShoppingItem.unpriced(
                        "鸡蛋", new BigDecimal("500"), "g")), new BigDecimal("100"));
        var byCount = service.estimateCost(
                List.of(com.example.ilinkbot.model.grocery.ShoppingItem.unpriced(
                        "鸡蛋", new BigDecimal("5"), "个")), new BigDecimal("100"));

        assertThat(byMass.success()).isTrue();
        assertThat(byMass.estimatedTotal()).isEqualByComparingTo("8.00");
        assertThat(byCount.success()).isTrue();
        assertThat(byCount.estimatedTotal()).isEqualByComparingTo("4.00");
        verifyNoInteractions(estimator);
    }

    @Test
    void deductsLiquidInventoryAcrossLiterAndMilliliter() {
        GroceryPriceEstimator estimator = mock(GroceryPriceEstimator.class);
        GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), estimator);

        var shopping = service.generateShoppingList(
                List.of(new Ingredient("牛奶", new BigDecimal("1500"), "ml")),
                List.of(new Ingredient("牛奶", BigDecimal.ONE, "L")));

        assertThat(shopping.success()).isTrue();
        assertThat(shopping.shoppingItems()).singleElement().satisfies(item -> {
            assertThat(item.name()).isEqualTo("牛奶");
            assertThat(item.quantity()).isEqualByComparingTo("500");
            assertThat(item.unit()).isEqualTo("ml");
        });
    }

    @Test
    void acceptsCookingOilStoredInMilliliters() {
        GroceryPriceEstimator estimator = mock(GroceryPriceEstimator.class);
        GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), estimator);

        var shopping = service.generateShoppingList(
                List.of(new Ingredient("食用油", new BigDecimal("20"), "ml")),
                List.of(new Ingredient("食用油", new BigDecimal("500"), "ml")));

        assertThat(shopping.success()).isTrue();
        assertThat(shopping.shoppingItems()).isEmpty();
        assertThat(shopping.warnings()).anyMatch(value -> value.contains("基础调味品"));
    }

    @Test
    void treatsIncompatibleUnitStockAsAlreadyAvailableInsteadOfBuyingAgain() {
        GroceryPriceEstimator estimator = mock(GroceryPriceEstimator.class);
        GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), estimator);

        var shopping = service.generateShoppingList(List.of(
                new Ingredient("鸡蛋", new BigDecimal("150"), "g"),
                new Ingredient("番茄", new BigDecimal("360"), "g"),
                new Ingredient("香菇", new BigDecimal("150"), "g"),
                new Ingredient("西兰花", new BigDecimal("180"), "g")
        ), List.of(
                new Ingredient("鸡蛋", new BigDecimal("6"), "个"),
                new Ingredient("番茄", new BigDecimal("4"), "个"),
                new Ingredient("西兰花", new BigDecimal("300"), "g")));

        assertThat(shopping.success()).isTrue();
        assertThat(shopping.shoppingItems()).extracting("name").containsExactly("香菇");
        assertThat(shopping.shoppingItems()).singleElement().satisfies(item ->
                assertThat(item.quantity()).isEqualByComparingTo("150"));
        assertThat(shopping.warnings()).anyMatch(value -> value.contains("库存已有鸡蛋"));
        assertThat(shopping.warnings()).anyMatch(value -> value.contains("库存已有番茄"));
    }

    @Test
    void deductsStockAcrossIngredientNameVariants() {
        GroceryPriceEstimator estimator = mock(GroceryPriceEstimator.class);
        GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), estimator);

        var shopping = service.generateShoppingList(
                List.of(new Ingredient("西蓝花", new BigDecimal("180"), "克")),
                List.of(new Ingredient("西兰花", new BigDecimal("300"), "g")));

        assertThat(shopping.success()).isTrue();
        assertThat(shopping.shoppingItems()).isEmpty();
    }
}
