package com.example.ilinkbot.routing.analytics;

import java.time.Instant;

/** 路由指标查询条件。 */
public record RoutingMetricsQuery(
        Long userId,
        Instant from,
        Instant to
) {
    public RoutingMetricsQuery {
        // 时间过滤为可选
    }
}
