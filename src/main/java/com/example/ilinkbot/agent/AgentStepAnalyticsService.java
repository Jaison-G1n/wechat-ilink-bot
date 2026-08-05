package com.example.ilinkbot.agent;

import com.example.ilinkbot.db.model.agent.AgentStepSnapshot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 工具步骤可观测：调用数、缓存命中、每工具延迟分位、估算 Token 与重试节省。 */
@Service
@RequiredArgsConstructor
public class AgentStepAnalyticsService {

    private final AgentStepSnapshotService snapshotService;

    public AgentStepMetricsSnapshot snapshot(AgentStepQuery query) {
        List<AgentStepSnapshot> steps = snapshotService.recent(query.userId(), 5000)
                .stream()
                .filter(step -> query.from() == null || !step.startedAt().isBefore(query.from()))
                .filter(step -> query.to() == null || !step.startedAt().isAfter(query.to()))
                .toList();
        long total = steps.size();
        long real = steps.stream()
                .filter(step -> step.status().equals(AgentStepStatus.SUCCEEDED.name())
                        || step.status().equals(AgentStepStatus.FAILED.name()))
                .count();
        long cacheHits = steps.stream()
                .filter(step -> step.status().equals(AgentStepStatus.CACHE_HIT.name()))
                .count();
        double hitRate = total == 0 ? 0 : (double) cacheHits / total;

        Map<String, Long> perToolCalls = countBy(steps, AgentStepSnapshot::toolName);
        Map<String, Long> perToolCacheHits = steps.stream()
                .filter(step -> step.status().equals(AgentStepStatus.CACHE_HIT.name()))
                .collect(Collectors.groupingBy(AgentStepSnapshot::toolName, Collectors.counting()));
        Map<String, Long> perToolFailures = steps.stream()
                .filter(step -> step.status().equals(AgentStepStatus.FAILED.name()))
                .collect(Collectors.groupingBy(AgentStepSnapshot::toolName, Collectors.counting()));

        Map<String, List<Long>> durationsByTool = new LinkedHashMap<>();
        for (AgentStepSnapshot step : steps) {
            if (step.durationMs() != null) {
                durationsByTool.computeIfAbsent(step.toolName(), ignored -> new ArrayList<>())
                        .add(step.durationMs());
            }
        }
        Map<String, Long> p50 = new LinkedHashMap<>();
        Map<String, Long> p95 = new LinkedHashMap<>();
        durationsByTool.forEach((tool, values) -> {
            List<Long> sorted = values.stream().sorted().toList();
            p50.put(tool, sorted.get(Math.max(0, (int) Math.ceil(0.5 * sorted.size()) - 1)));
            p95.put(tool, sorted.get(Math.max(0, (int) Math.ceil(0.95 * sorted.size()) - 1)));
        });

        long argumentTokens = steps.stream()
                .mapToLong(step -> step.estimatedArgumentTokens() == null ? 0 : step.estimatedArgumentTokens())
                .sum();
        long resultTokens = steps.stream()
                .mapToLong(step -> step.estimatedResultTokens() == null ? 0 : step.estimatedResultTokens())
                .sum();
        long averageRealMs = real == 0 ? 0 : durationsByTool.values().stream()
                .flatMap(List::stream).mapToLong(Long::longValue).sum() / real;
        return new AgentStepMetricsSnapshot(query, total, real, cacheHits, hitRate,
                perToolCalls, perToolCacheHits, perToolFailures, p50, p95,
                argumentTokens, resultTokens, cacheHits, cacheHits * averageRealMs);
    }

    private Map<String, Long> countBy(List<AgentStepSnapshot> steps,
            java.util.function.Function<AgentStepSnapshot, String> keyExtractor) {
        return steps.stream().collect(Collectors.groupingBy(keyExtractor, Collectors.counting()));
    }
}
