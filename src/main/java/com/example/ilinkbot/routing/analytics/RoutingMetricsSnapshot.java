package com.example.ilinkbot.routing.analytics;

import java.util.Map;

/** 路由效果快照：命中率、延迟分位、失败与话题切换分布。 */
public record RoutingMetricsSnapshot(
        RoutingMetricsQuery query,
        long totalMessages,
        long expectedInputHits,
        long ruleHits,
        long modelCalledCount,
        long legacyFallbackCount,
        long plainChatFallbackCount,
        long clarificationCount,
        Map<String, Long> skillHits,
        Map<String, Long> actionHits,
        long p50TotalLatencyMs,
        long p95TotalLatencyMs,
        Long p50ModelLatencyMs,
        Long p95ModelLatencyMs,
        double avgModelCallsPerMessage,
        Map<String, Long> failureReasonDistribution,
        Map<String, Long> relationDistribution
) {
    public RoutingMetricsSnapshot {
        skillHits = skillHits == null ? Map.of() : Map.copyOf(skillHits);
        actionHits = actionHits == null ? Map.of() : Map.copyOf(actionHits);
        failureReasonDistribution = failureReasonDistribution == null ? Map.of()
                : Map.copyOf(failureReasonDistribution);
        relationDistribution = relationDistribution == null ? Map.of() : Map.copyOf(relationDistribution);
    }
}
