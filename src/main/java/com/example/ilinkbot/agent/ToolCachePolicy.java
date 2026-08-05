package com.example.ilinkbot.agent;

import java.time.Duration;

public record ToolCachePolicy(
        ToolCacheCategory category,
        boolean eligible,
        Duration ttl
) {
    public static ToolCachePolicy write() {
        return new ToolCachePolicy(ToolCacheCategory.WRITE, false, Duration.ZERO);
    }

    public static ToolCachePolicy read(Duration ttl) {
        return new ToolCachePolicy(ToolCacheCategory.READ, true, ttl);
    }

    public static ToolCachePolicy deterministic(Duration ttl) {
        return new ToolCachePolicy(ToolCacheCategory.DETERMINISTIC_CALCULATION, true, ttl);
    }
}
