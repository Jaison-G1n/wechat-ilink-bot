package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.routing.ExpectedInputMatcher.QuantityValue;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExpectedInputMatcherTests {

    private final ExpectedInputMatcher matcher = new ExpectedInputMatcher(new ClockProvider());

    @Test
    void parsesMoneyLocally() {
        ExpectedInputMatch match = matcher.match("预算一百左右",
                List.of(new ExpectedInputSchema("budget", FieldType.MONEY, true, "CNY", null, List.of(), null)));
        assertThat(match.mismatch()).isFalse();
        assertThat(match.matched().get("budget")).isEqualTo(100.0);

        ExpectedInputMatch withUnit = matcher.match("100元",
                List.of(new ExpectedInputSchema("budget", FieldType.MONEY, true, "CNY", null, List.of(), null)));
        assertThat(withUnit.matched().get("budget")).isEqualTo(100.0);

        ExpectedInputMatch plain = matcher.match("不超过一百",
                List.of(new ExpectedInputSchema("budget", FieldType.MONEY, true, "CNY", null, List.of(), null)));
        assertThat(plain.matched().get("budget")).isEqualTo(100.0);
    }

    @Test
    void parsesPeopleDateDistanceAndDurationLocally() {
        assertThat(matcher.match("3个人", List.of(peopleSchema())).matched().get("peopleCount")).isEqualTo(3);
        assertThat(matcher.match("两个人", List.of(peopleSchema())).matched().get("peopleCount")).isEqualTo(2);
        assertThat(matcher.match("30分钟", List.of(durationSchema())).matched().get("durationMinutes")).isEqualTo(30);
        assertThat(matcher.match("5公里", List.of(distanceSchema())).matched().get("distanceKm")).isEqualTo(5.0);
        assertThat((String) matcher.match("明天", List.of(dateSchema())).matched().get("date")).isNotBlank();
        assertThat(matcher.match("跑步", List.of(enumSchema())).matched().get("type")).isEqualTo("RUNNING");
    }

    @Test
    void typeMismatchReturnsMismatchInsteadOfForcingWrite() {
        ExpectedInputMatch match = matcher.match("3个人吃饭",
                List.of(new ExpectedInputSchema("budget", FieldType.MONEY, true, "CNY", null, List.of(), null)));
        assertThat(match.matched()).isEmpty();
        assertThat(match.mismatch()).isTrue();
    }

    @Test
    void quantityKeepsValueAndUnit() {
        ExpectedInputMatch match = matcher.match("5公斤鸡肉",
                List.of(new ExpectedInputSchema("quantity", FieldType.QUANTITY, true, null, null, List.of(), null)));
        QuantityValue value = (QuantityValue) match.matched().get("quantity");
        assertThat(value.value()).isEqualByComparingTo(BigDecimal.valueOf(5));
        assertThat(value.unit()).isEqualTo("公斤");
    }

    private ExpectedInputSchema peopleSchema() {
        return new ExpectedInputSchema("peopleCount", FieldType.INTEGER, true, null, null, List.of(), null);
    }

    private ExpectedInputSchema durationSchema() {
        return new ExpectedInputSchema("durationMinutes", FieldType.INTEGER, true, null, null, List.of(), null);
    }

    private ExpectedInputSchema distanceSchema() {
        return new ExpectedInputSchema("distanceKm", FieldType.DISTANCE, true, null, "km", List.of(), null);
    }

    private ExpectedInputSchema dateSchema() {
        return new ExpectedInputSchema("date", FieldType.DATE, true, null, null, List.of(), null);
    }

    private ExpectedInputSchema enumSchema() {
        return new ExpectedInputSchema("type", FieldType.ENUM, true, null, null,
                List.of("RUNNING", "WALKING", "CYCLING", "SWIMMING"), null);
    }
}
