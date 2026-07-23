package com.example.ilinkbot.service.grocery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.grocery.GroceryPriceQuote;
import com.example.ilinkbot.model.grocery.GroceryPriceQuote.PriceSource;
import com.example.ilinkbot.model.grocery.Ingredient;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class GroceryServiceTests {

    private final GroceryPriceEstimator priceEstimator = mock(GroceryPriceEstimator.class);
    private final GroceryService service = new GroceryService(new LocalGroceryPriceCatalog(), priceEstimator);

    @Test
    void subtractsAvailableIngredientsAndConvertsMassUnits() {
        var required = List.of(
                ingredient("猪肉", "500", "克"),
                ingredient("鸡蛋", "3", "个"),
                ingredient("白菜", "0.5", "千克")
        );
        var available = List.of(
                ingredient("猪肉", "0.2", "千克"),
                ingredient("鸡蛋", "3", "枚")
        );

        var result = service.generateShoppingList(required, available);

        assertThat(result.success()).isTrue();
        assertThat(result.shoppingItems())
                .extracting(ShoppingItem::name, ShoppingItem::quantity, ShoppingItem::unit)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("猪肉", new BigDecimal("3E+2"), "克"),
                        org.assertj.core.groups.Tuple.tuple("白菜", new BigDecimal("0.5"), "千克")
                );
    }

    @Test
    void warnsInsteadOfGuessingWhenStockUnitIsIncompatible() {
        var result = service.generateShoppingList(
                List.of(ingredient("白菜", "300", "克")),
                List.of(ingredient("白菜", "0.5", "颗"))
        );

        assertThat(result.success()).isTrue();
        assertThat(result.shoppingItems()).extracting(ShoppingItem::quantity)
                .containsExactly(new BigDecimal("3E+2"));
        assertThat(result.warnings()).singleElement().asString().contains("无法换算");
    }

    @Test
    void estimatesPricesAndReportsWithinBudget() {
        var items = List.of(
                ShoppingItem.unpriced("猪肉", new BigDecimal("300"), "克"),
                ShoppingItem.unpriced("鸡翅", new BigDecimal("0.5"), "千克"),
                ShoppingItem.unpriced("青椒", new BigDecimal("2"), "个")
        );

        var result = service.estimateCost(items, new BigDecimal("100"));

        assertThat(result.success()).isTrue();
        assertThat(result.estimatedTotal()).isEqualByComparingTo("51.00");
        assertThat(result.withinBudget()).isTrue();
        assertThat(result.overBudgetAmount()).isEqualByComparingTo("0.00");
        assertThat(result.shoppingItems()).extracting(ShoppingItem::estimatedPrice)
                .containsExactly(new BigDecimal("18.00"), new BigDecimal("28.00"), new BigDecimal("5.00"));
        assertThat(result.shoppingItems()).extracting(ShoppingItem::priceSource)
                .containsOnly("LOCAL_PRICE_TABLE");
        verify(priceEstimator, never()).estimate(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString());
    }

    @Test
    void reportsAmountOverBudget() {
        var result = service.estimateCost(
                List.of(ShoppingItem.unpriced("猪肉", new BigDecimal("2"), "千克")),
                new BigDecimal("100")
        );

        assertThat(result.success()).isTrue();
        assertThat(result.withinBudget()).isFalse();
        assertThat(result.overBudgetAmount()).isEqualByComparingTo("20.00");
        assertThat(result.message()).contains("调整菜单");
    }

    @Test
    void fallsBackToModelEstimateWhenLocalPriceIsMissing() {
        when(priceEstimator.estimate("牛排", "克")).thenReturn(Optional.of(
                new GroceryPriceQuote(new BigDecimal("120"), "千克", PriceSource.MODEL_ESTIMATE, "LOW")));

        var result = service.estimateCost(
                List.of(ShoppingItem.unpriced("牛排", new BigDecimal("300"), "克")),
                new BigDecimal("100")
        );

        assertThat(result.success()).isTrue();
        assertThat(result.estimatedTotal()).isEqualByComparingTo("36.00");
        assertThat(result.shoppingItems()).singleElement().satisfies(item -> {
            assertThat(item.priceSource()).isEqualTo("MODEL_ESTIMATE");
            assertThat(item.priceConfidence()).isEqualTo("LOW");
        });
    }

    @Test
    void doesNotTreatIngredientAsFreeWhenModelEstimateFails() {
        when(priceEstimator.estimate("牛排", "克")).thenReturn(Optional.empty());

        var result = service.estimateCost(
                List.of(ShoppingItem.unpriced("牛排", new BigDecimal("300"), "克")),
                new BigDecimal("100")
        );

        assertThat(result.success()).isFalse();
        assertThat(result.unknownPriceIngredients()).containsExactly("牛排");
        assertThat(result.message()).contains("不能判断");
    }

    private Ingredient ingredient(String name, String quantity, String unit) {
        return new Ingredient(name, new BigDecimal(quantity), unit);
    }
}
