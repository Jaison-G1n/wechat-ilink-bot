package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SingleNoteRouteClassifierTests {

    private final FastTextRouteClassifier classifier = new FastTextRouteClassifier();

    @Test
    void singleTestNoteRequestsUseToolAgentRoute() {
        assertThat(classifier.classify("生成一篇测试笔记并立即发布到小红书"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("确认立即发布"))
                .isEqualTo(FastTextRoute.TOOL_AGENT);
    }
}
