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
        assertThat(classifier.classify("可以"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("把周三晚餐换成鸡胸肉"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("调整菜单，周五不要鱼"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
    }
}
