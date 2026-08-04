package com.example.ilinkbot.routing.analytics;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 路由效果统计：命中率、模型调用比例、延迟分位、失败分布。不为统计再次调用模型。 */
@Service
@RequiredArgsConstructor
public class RoutingAnalyticsService {

    private final RoutingAnalyticsRepository repository;

    public RoutingMetricsSnapshot snapshot(RoutingMetricsQuery query) {
        long total = repository.countRoutingRows(query, null);
        long expectedInputHits = repository.countRoutingRows(query, "expected_input_matched = 1");
        long ruleHits = repository.countRoutingRows(query, "rule_matched = 1");
        long modelCalled = repository.countRoutingRows(query, "model_called = 1");
        long legacyFallback = repository.countRoutingRows(query, "fallback_target = 'LEGACY'");
        long plainChatFallback = repository.countRoutingRows(query, "fallback_target = 'PLAIN_CHAT'");
        long clarification = repository.countRoutingRows(query, "clarification_required = 1");
        long p50Total = percentile(repository.totalLatencies(query), 50);
        long p95Total = percentile(repository.totalLatencies(query), 95);
        List<Long> modelLatencies = repository.modelLatencies(query);
        Long p50Model = modelLatencies.isEmpty() ? null : percentile(modelLatencies, 50);
        Long p95Model = modelLatencies.isEmpty() ? null : percentile(modelLatencies, 95);
        double avgModelCalls = total == 0 ? 0 : (double) modelCalled / total;
        return new RoutingMetricsSnapshot(query, total, expectedInputHits, ruleHits, modelCalled,
                legacyFallback, plainChatFallback, clarification,
                repository.groupBy(query, "skill_code"),
                repository.groupBy(query, "action_code"),
                p50Total, p95Total, p50Model, p95Model, avgModelCalls,
                repository.groupErrorCodes(query),
                repository.groupBy(query, "relation"));
    }

    public List<RoutingFailureSample> failures(RoutingMetricsQuery query, int limit) {
        return repository.failureSamples(query, limit);
    }

    /** nearest-rank 百分位。 */
    static long percentile(List<Long> values, int p) {
        if (values.isEmpty()) {
            return 0;
        }
        List<Long> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        index = Math.max(0, Math.min(sorted.size() - 1, index));
        return sorted.get(index);
    }
}
