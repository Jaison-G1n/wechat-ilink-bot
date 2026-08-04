package com.example.ilinkbot.routing.replay;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** 路由回放样本（真实表达，脱敏后保存）。 */
public record RouteReplayCase(
        String caseId,
        String normalizedText,
        String contextScenario,
        String activeSkillCode,
        String activeActionCode,
        List<com.example.ilinkbot.routing.ExpectedInputSchema> expectedInputSchema,
        String expectedRelation,
        String expectedSkillCode,
        String expectedActionCode,
        String expectedFallback,
        Map<String, Object> expectedParameters,
        String riskLevel,
        boolean enabled,
        String source,
        String notes,
        Instant createdAt,
        Instant updatedAt
) {
    public RouteReplayCase {
        expectedInputSchema = expectedInputSchema == null ? List.of() : List.copyOf(expectedInputSchema);
        expectedParameters = expectedParameters == null ? Map.of() : Map.copyOf(expectedParameters);
    }
}
