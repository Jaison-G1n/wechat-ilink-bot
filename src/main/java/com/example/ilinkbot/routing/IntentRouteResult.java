package com.example.ilinkbot.routing;

import java.util.List;
import java.util.Map;

/** IntentModelRouter 的结构化输出。最终判定仍由服务端二次校验完成。 */
public record IntentRouteResult(
        String relation,
        String skillCode,
        String actionCode,
        Map<String, Object> parameters,
        List<String> ambiguities,
        Double modelConfidence,
        String reason
) {
    public IntentRouteResult {
        parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
        ambiguities = ambiguities == null ? List.of() : List.copyOf(ambiguities);
    }
}
