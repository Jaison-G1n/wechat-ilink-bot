package com.example.ilinkbot.service.health;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.model.health.HealthPlanningParseResult;
import java.util.List;
import org.junit.jupiter.api.Test;

class HealthPlanningResponseFormatterTests {

    private final HealthPlanningResponseFormatter formatter = new HealthPlanningResponseFormatter();

    @Test
    void rendersUserFacingQuestionsWithoutInternalFieldNames() {
        String reply = formatter.missing(new HealthPlanningParseResult(
                true, false, null, List.of("peopleCount", "availableMinutes"), List.of(), null, null));

        assertThat(reply).contains("这次一共几个人？", "今晚可用于运动多少分钟？");
        assertThat(reply).doesNotContain("peopleCount", "availableMinutes");
    }
}
