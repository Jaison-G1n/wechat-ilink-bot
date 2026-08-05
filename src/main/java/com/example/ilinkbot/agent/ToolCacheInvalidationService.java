package com.example.ilinkbot.agent;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** 写工具成功后主动失效关联只读缓存；覆盖不全的域由短 TTL 兜底。 */
@Component
public class ToolCacheInvalidationService {

    private static final Map<String, List<String>> WRITE_TO_READ = Map.of(
            "update_pantry_items", List.of("get_pantry_items"),
            "update_user_health_profile", List.of("get_user_health_profile"),
            "record_activity", List.of("get_exercise_summary"));

    public void invalidateAfterWrite(String toolName, Long userId, AgentStepSnapshotService snapshotService) {
        List<String> readTools = WRITE_TO_READ.get(toolName);
        if (readTools != null && userId != null) {
            snapshotService.invalidateByTools(userId, readTools);
        }
    }
}
