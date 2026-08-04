package com.example.ilinkbot.routing.replay;

import java.util.List;

/** dry-run 回放结果。 */
public record RouteReplayResult(
        String caseId,
        boolean matched,
        String actualRelation,
        String actualSkillCode,
        String actualActionCode,
        String actualFallback,
        List<String> mismatchReasons
) {
    public RouteReplayResult {
        mismatchReasons = mismatchReasons == null ? List.of() : List.copyOf(mismatchReasons);
    }
}
