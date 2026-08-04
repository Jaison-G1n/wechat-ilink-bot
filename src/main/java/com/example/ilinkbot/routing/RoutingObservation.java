package com.example.ilinkbot.routing;

/** 单轮路由的可变观察结果，用于写入路由指标审计。 */
public final class RoutingObservation {

    public final String routeStage = "ROUTING";
    public boolean expectedInputMatched;
    public boolean ruleMatched;
    public boolean modelCalled;
    public String modelName;
    public Integer modelLatencyMs;
    public long totalLatencyMs;
    public Integer inputTokens;
    public Integer outputTokens;
    public String fallbackTarget = "";
    public String fallbackReason = "";
    public boolean clarificationRequired;
    public int routeCandidateCount;
    public String finalRouteSource = "";
    public boolean runtimeEnabled = true;
    public String responseStatus = "";
    public String relation = "";
    public String skillCode = "";
    public String actionCode = "";
    public String riskLevel = "";
    public String decision = "";
    public String errorCode = "";
    public String errorMessage = "";

    public void markExpectedInput() {
        this.expectedInputMatched = true;
        this.finalRouteSource = "EXPECTED_INPUT";
        this.responseStatus = "HANDLED";
    }

    public void markRule(String relation, String skillCode, String actionCode, String riskLevel) {
        this.ruleMatched = true;
        this.relation = relation;
        this.skillCode = skillCode == null ? "" : skillCode;
        this.actionCode = actionCode == null ? "" : actionCode;
        this.riskLevel = riskLevel == null ? "" : riskLevel;
        this.finalRouteSource = "RULE";
        this.responseStatus = "HANDLED";
    }

    public void markLegacy(String relation) {
        this.relation = relation;
        this.fallbackTarget = "LEGACY";
        this.finalRouteSource = "LEGACY";
        this.responseStatus = "HANDLED";
    }

    public void markModel(Integer latencyMs, String name) {
        this.modelCalled = true;
        this.modelLatencyMs = latencyMs;
        this.modelName = name;
        this.finalRouteSource = "INTENT_MODEL";
    }

    public void markFallback(String target, String reason) {
        this.fallbackTarget = target == null ? "PLAIN_CHAT" : target;
        this.fallbackReason = reason == null ? "" : reason;
        this.finalRouteSource = "FALLBACK";
    }

    public void markClarification() {
        this.clarificationRequired = true;
        this.responseStatus = "CLARIFICATION";
    }
}
