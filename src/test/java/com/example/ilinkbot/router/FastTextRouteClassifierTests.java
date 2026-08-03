package com.example.ilinkbot.router;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FastTextRouteClassifierTests {

    private final FastTextRouteClassifier classifier = new FastTextRouteClassifier();

    @Test
    void routesOrdinaryConversationDirectlyToPlainChat() {
        assertThat(classifier.classify("你好")).isEqualTo(FastTextRoute.PLAIN_CHAT);
    }

    @Test
    void routesExplicitToolRequestsDirectlyToToolAgent() {
        assertThat(classifier.classify("南京天气怎么样")).isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("提醒我晚上运动")).isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("记录刚才跑步30分钟")).isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("查看我的笔记数据")).isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("小红书笔记流量怎么样")).isEqualTo(FastTextRoute.TOOL_AGENT);
        assertThat(classifier.classify("生成我的笔记数据报告")).isEqualTo(FastTextRoute.TOOL_AGENT);
    }

    @Test
    void routesAmbiguousCapabilityRequestsToSemanticFallback() {
        assertThat(classifier.classify("把上面的内容整理成可下载的东西"))
                .isEqualTo(FastTextRoute.SEMANTIC_FALLBACK);
    }
}
