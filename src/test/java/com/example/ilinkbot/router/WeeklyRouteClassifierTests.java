package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class WeeklyRouteClassifierTests {

    @Test
    void weeklyPlanAndConfirmationUseAgentRoute() {
        FastTextRouteClassifier classifier = new FastTextRouteClassifier();
        assertThat(classifier.classify("根据我的库存生成一周菜谱并定时发布到小红书"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("确认发布，每天20:00"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
    }
}
