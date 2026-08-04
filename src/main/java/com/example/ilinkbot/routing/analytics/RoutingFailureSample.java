package com.example.ilinkbot.routing.analytics;

import java.time.Instant;

/** 路由/执行失败样本，可用于人工转为回放案例。 */
public record RoutingFailureSample(
        String traceId,
        Long userId,
        String skillCode,
        String actionCode,
        String errorCode,
        String errorMessage,
        String relation,
        String fallbackTarget,
        Instant startedAt
) {
}
