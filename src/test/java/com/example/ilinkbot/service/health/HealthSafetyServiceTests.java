package com.example.ilinkbot.service.health;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;

class HealthSafetyServiceTests {
    private final HealthSafetyService service = new HealthSafetyService();

    @Test
    void blocksCurrentFirstPersonSymptoms() {
        assertThat(service.shouldBlockWorkout("我现在胸痛，帮我安排训练")).isTrue();
        assertThat(service.shouldBlockWorkout("本人刚刚严重头晕")).isTrue();
    }

    @Test
    void doesNotMisreadNegationDiscussionOrThirdPerson() {
        assertThat(service.shouldBlockWorkout("我没有胸痛，想了解训练计划")).isFalse();
        assertThat(service.shouldBlockWorkout("如何处理胸痛？")).isFalse();
        assertThat(service.shouldBlockWorkout("朋友胸痛应该怎么办")).isFalse();
    }
}

