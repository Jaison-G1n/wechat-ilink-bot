package com.example.ilinkbot.agent;

import com.example.ilinkbot.config.AgentStepCacheProperties;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** 只读缓存策略注册表：按 toolName 维护可缓存性与 TTL，配置可覆盖。 */
@Component
public class ToolCachePolicyRegistry {

    private final Map<String, ToolCachePolicy> policies = new ConcurrentHashMap<>();

    public ToolCachePolicyRegistry(AgentStepCacheProperties properties) {
        register("get_weather", ToolCachePolicy.read(Duration.ofSeconds(120)));
        register("get_user_health_profile", ToolCachePolicy.read(Duration.ofSeconds(180)));
        register("get_pantry_items", ToolCachePolicy.read(Duration.ofSeconds(60)));
        register("get_exercise_summary", ToolCachePolicy.read(Duration.ofSeconds(60)));
        register("query_my_note_traffic", ToolCachePolicy.read(Duration.ofSeconds(120)));
        register("calculate_meal_nutrition", ToolCachePolicy.deterministic(Duration.ofHours(24)));
        register("calculate_daily_energy_out", ToolCachePolicy.deterministic(Duration.ofHours(24)));
        register("estimate_exercise_energy", ToolCachePolicy.deterministic(Duration.ofHours(24)));
        applyOverrides(properties);
    }

    public ToolCachePolicy policyFor(String toolName) {
        return policies.getOrDefault(toolName, ToolCachePolicy.write());
    }

    public boolean isReadOnly(String toolName) {
        return policyFor(toolName).eligible();
    }

    private void register(String toolName, ToolCachePolicy policy) {
        policies.put(toolName, policy);
    }

    private void applyOverrides(AgentStepCacheProperties properties) {
        properties.getToolTtls().forEach((toolName, ttl) -> {
            ToolCachePolicy existing = policies.getOrDefault(toolName, ToolCachePolicy.read(ttl));
            policies.put(toolName, new ToolCachePolicy(existing.category(), existing.eligible(), ttl));
        });
        properties.getCachePolicyOverrides().forEach((toolName, categoryName) -> {
            ToolCacheCategory category = ToolCacheCategory.valueOf(categoryName.toUpperCase());
            ToolCachePolicy existing = policies.getOrDefault(toolName, ToolCachePolicy.write());
            Duration ttl = existing.ttl();
            if (ttl.isZero() || ttl.isNegative()) {
                ttl = properties.getDefaultTtl();
            }
            boolean eligible = category == ToolCacheCategory.READ
                    || category == ToolCacheCategory.DETERMINISTIC_CALCULATION;
            policies.put(toolName, new ToolCachePolicy(category, eligible, ttl));
        });
    }
}
