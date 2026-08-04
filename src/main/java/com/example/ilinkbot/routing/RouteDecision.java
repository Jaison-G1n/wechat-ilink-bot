package com.example.ilinkbot.routing;

import com.example.ilinkbot.skill.api.RiskLevel;
import java.util.List;
import java.util.Map;

/** 路由决策：服务端最终决定。 */
public record RouteDecision(
        RouteType routeType,
        RelationType relation,
        String skillCode,
        String actionCode,
        Map<String, Object> extractedParameters,
        int ruleScore,
        RiskLevel riskLevel,
        List<String> routeReasonCodes,
        double modelConfidence,
        List<String> ambiguities
) {
    public RouteDecision {
        extractedParameters = extractedParameters == null ? Map.of() : Map.copyOf(extractedParameters);
        routeReasonCodes = routeReasonCodes == null ? List.of() : List.copyOf(routeReasonCodes);
        ambiguities = ambiguities == null ? List.of() : List.copyOf(ambiguities);
    }

    public static RouteDecision none() {
        return new RouteDecision(RouteType.NONE, RelationType.AMBIGUOUS, null, null, Map.of(), 0, null,
                List.of(), 0, List.of());
    }

    public static RouteDecision skill(
            RelationType relation, String skillCode, String actionCode, Map<String, Object> parameters,
            int ruleScore, RiskLevel riskLevel, String... reasons) {
        return new RouteDecision(RouteType.SKILL, relation, skillCode, actionCode, parameters, ruleScore,
                riskLevel, List.of(reasons), 0, List.of());
    }

    public static RouteDecision legacy(RelationType relation, LegacyIntentType intent, int ruleScore,
            String... reasons) {
        return legacy(relation, intent, ruleScore, Map.of(), reasons);
    }

    public static RouteDecision legacy(RelationType relation, LegacyIntentType intent, int ruleScore,
            Map<String, Object> parameters, String... reasons) {
        return new RouteDecision(RouteType.LEGACY_DELEGATE, relation, null, intent.name(), parameters, ruleScore,
                RiskLevel.READ, List.of(reasons), 0, List.of());
    }
}
