package com.example.ilinkbot.service.grocery;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.service.grocery.LlmGroceryPriceEstimator.ModelPriceResponse;
import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

class LlmGroceryPriceEstimatorTests {

    @ParameterizedTest
    @CsvSource({
            "120, 千克, 120",
            "120, 公斤, 120",
            "60, 斤, 120",
            "60, 元/500克, 120",
            "12, 元/100克, 120",
            "0.12, 元/克, 120",
            "120, kg, 120"
    })
    void normalizesMassPriceToPricePerKilogram(String price, String unit, String expected) {
        var result = LlmGroceryPriceEstimator.normalizeResponse(
                new ModelPriceResponse(new BigDecimal(price), unit, "MEDIUM"), "克");

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().unitPrice()).isEqualByComparingTo(expected);
        assertThat(result.orElseThrow().baseUnit()).isEqualTo("千克");
    }

    @ParameterizedTest
    @CsvSource({"个", "只", "枚", "颗", "元/个"})
    void normalizesCountPriceToPricePerItem(String unit) {
        var result = LlmGroceryPriceEstimator.normalizeResponse(
                new ModelPriceResponse(new BigDecimal("2.5"), unit, "LOW"), "个");

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().unitPrice()).isEqualByComparingTo("2.5");
        assertThat(result.orElseThrow().baseUnit()).isEqualTo("个");
    }

    @Test
    void rejectsCountPriceForMassPurchase() {
        var result = LlmGroceryPriceEstimator.normalizeResponse(
                new ModelPriceResponse(new BigDecimal("2.5"), "个", "LOW"), "克");

        assertThat(result).isEmpty();
    }
}
