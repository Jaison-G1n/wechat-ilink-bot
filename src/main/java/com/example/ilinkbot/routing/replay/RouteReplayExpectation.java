package com.example.ilinkbot.routing.replay;

import java.util.Map;

/** 从回放样本提取的期望结果。 */
public record RouteReplayExpectation(
        String expectedRelation,
        String expectedSkillCode,
        String expectedActionCode,
        String expectedFallback,
        Map<String, Object> expectedParameters
) {
    public static RouteReplayExpectation from(RouteReplayCase replayCase) {
        return new RouteReplayExpectation(
                replayCase.expectedRelation(),
                replayCase.expectedSkillCode(),
                replayCase.expectedActionCode(),
                replayCase.expectedFallback(),
                replayCase.expectedParameters());
    }
}
