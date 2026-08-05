package com.example.ilinkbot.agent;

import java.util.Map;

public record AgentStepMetricsSnapshot(
        AgentStepQuery query,
        long totalSteps,
        long realExecutions,
        long cacheHits,
        double cacheHitRate,
        Map<String, Long> perToolCalls,
        Map<String, Long> perToolCacheHits,
        Map<String, Long> perToolFailures,
        Map<String, Long> perToolP50Ms,
        Map<String, Long> perToolP95Ms,
        long estimatedArgumentTokens,
        long estimatedResultTokens,
        long skippedRealCalls,
        long savedEstimatedMs
) {
    public AgentStepMetricsSnapshot {
        perToolCalls = perToolCalls == null ? Map.of() : Map.copyOf(perToolCalls);
        perToolCacheHits = perToolCacheHits == null ? Map.of() : Map.copyOf(perToolCacheHits);
        perToolFailures = perToolFailures == null ? Map.of() : Map.copyOf(perToolFailures);
        perToolP50Ms = perToolP50Ms == null ? Map.of() : Map.copyOf(perToolP50Ms);
        perToolP95Ms = perToolP95Ms == null ? Map.of() : Map.copyOf(perToolP95Ms);
    }
}
