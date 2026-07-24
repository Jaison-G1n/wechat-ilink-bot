package com.example.ilinkbot.service.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HealthPlanningRequestParserTests {
    private final HealthPlanningRequestParser parser = new HealthPlanningRequestParser();

    @Test
    void parsesFirstPersonCombinedPlanWithoutInventingOptionalConstraints() {
        var result = parser.parse("我今晚有40分钟，冰箱里有鸡蛋、鸡胸肉和西兰花，正在减脂，帮我安排吃什么和练什么");
        assertThat(result.success()).isTrue();
        assertThat(result.complete()).isTrue();
        assertThat(result.request().peopleCount()).isEqualTo(1);
        assertThat(result.request().availableMinutes()).isEqualTo(40);
        assertThat(result.request().equipment()).isEmpty();
        assertThat(result.request().location()).isNull();
        assertThat(result.request().maxIntensity()).isNull();
        assertThat(result.request().consumedCalories()).isNull();
        assertThat(result.warnings()).anyMatch(value -> value.contains("摄入"));
    }

    @Test
    void reportsBlockingFieldsInsteadOfUsingDefaults() {
        var result = parser.parse("帮我们安排今晚吃什么和练什么");
        assertThat(result.complete()).isFalse();
        assertThat(result.missingFields()).containsExactlyInAnyOrder("peopleCount", "availableMinutes");
    }

    @Test
    void recognizesExpandedFirstPersonExpressionsAsOnePerson() {
        for (String text : java.util.List.of(
                "我正在减脂，今晚有40分钟，安排吃什么和练什么",
                "结合我的健身档案，今晚有40分钟，为我规划饮食和运动",
                "我想减脂，今晚有40分钟，我需要一套晚餐和训练计划")) {
            var result = parser.parse(text);
            assertThat(result.complete()).isTrue();
            assertThat(result.request().peopleCount()).isEqualTo(1);
            assertThat(result.warnings()).noneMatch(value -> value.contains("暂按1人"));
        }
    }

    @Test
    void defaultsToOnePersonWithWarningWhenNoSubjectIsPresent() {
        var result = parser.parse("今晚有40分钟，安排吃什么和练什么");

        assertThat(result.complete()).isTrue();
        assertThat(result.request().peopleCount()).isEqualTo(1);
        assertThat(result.warnings()).anyMatch(value -> value.contains("暂按1人规划"));
    }

    @Test
    void explicitPeopleCountWinsWithoutDefaultWarning() {
        var result = parser.parse("今晚3个人，有40分钟，安排吃什么和练什么");

        assertThat(result.complete()).isTrue();
        assertThat(result.request().peopleCount()).isEqualTo(3);
        assertThat(result.warnings()).noneMatch(value -> value.contains("暂按1人"));
    }

    @Test
    void mergesFollowUpWithPriorPlanWithoutInheritingWriteFlags() {
        var original = parser.parse("我今晚有40分钟，冰箱有鸡蛋和西兰花，不吃辣，帮我安排吃什么和练什么并保存运动计划");
        var result = parser.parse("改成30分钟，换一道菜", original.request());

        assertThat(result.complete()).isTrue();
        assertThat(result.request().peopleCount()).isEqualTo(1);
        assertThat(result.request().availableMinutes()).isEqualTo(30);
        assertThat(result.request().dietaryRestrictions()).isEqualTo("不吃辣");
        assertThat(result.request().availableIngredients()).extracting("name").contains("鸡蛋", "西兰花");
        assertThat(result.request().saveWorkoutPlan()).isFalse();
        assertThat(result.request().persistCompletedActivities()).isFalse();
    }

    @Test
    void enablesPersistenceOnlyForExplicitCommands() {
        var ordinary = parser.parse("我刚刚跑了25分钟，今晚还有40分钟，帮我安排晚餐和训练");
        assertThat(ordinary.request().persistCompletedActivities()).isFalse();
        assertThat(ordinary.request().saveWorkoutPlan()).isFalse();

        var explicit = parser.parse("记录我刚刚高强度跑了25分钟，今晚还有40分钟，帮我安排晚餐和训练并保存运动计划");
        assertThat(explicit.request().persistCompletedActivities()).isTrue();
        assertThat(explicit.request().saveWorkoutPlan()).isTrue();
    }
}
