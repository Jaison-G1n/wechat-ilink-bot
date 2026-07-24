package com.example.ilinkbot.intent;

import static org.assertj.core.api.Assertions.assertThat;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.example.ilinkbot.config.IntentModelProperties;
import org.junit.jupiter.api.Test;

class HealthIntentRoutingTests {
    private final LargeLanguageModelIntentDetector detector = detector();

    private LargeLanguageModelIntentDetector detector() {
        IntentModelProperties properties = new IntentModelProperties();
        properties.setApiKey("");
        return new LargeLanguageModelIntentDetector(null, properties, new ObjectMapper());
    }

    @Test
    void routesExplicitActualRecordBeforePlanning() {
        assertThat(detector.detect("记录我刚刚跑了25分钟").type())
                .isEqualTo(SemanticTextIntentType.ACTIVITY_RECORD);
    }

    @Test
    void routesOnlyExplicitCombinedPlanToHealthPlanning() {
        assertThat(detector.detect("冰箱里有鸡蛋，帮我安排今晚吃什么和练什么").type())
                .isEqualTo(SemanticTextIntentType.HEALTH_PLANNING);
        assertThat(detector.detect("帮我安排三个人的晚餐菜单").type())
                .isEqualTo(SemanticTextIntentType.DINNER_PLANNING);
        assertThat(detector.detect("今晚三个人吃饭，预算100块，冰箱里有鸡蛋、番茄和半颗白菜，"
                + "有一个人不吃辣，想吃两荤一素，帮我安排菜单").type())
                .isEqualTo(SemanticTextIntentType.DINNER_PLANNING);
    }

    @Test
    void doesNotClassifySingleToolQuestionsAsHealthPlanning() {
        // Missing API configuration falls back to CHAT after the conservative local rules decline the request.
        assertThat(detector.detect("鸡蛋还有几个？").type()).isEqualTo(SemanticTextIntentType.CHAT);
        assertThat(detector.detect("跑步30分钟消耗多少？").type()).isEqualTo(SemanticTextIntentType.CHAT);
        assertThat(detector.detect("你好").type()).isEqualTo(SemanticTextIntentType.CHAT);
    }
}
