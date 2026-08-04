package com.example.ilinkbot.routing;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord;
import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord.RoutingMetrics;
import com.example.ilinkbot.skill.runtime.audit.AuditRuntime;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 把单轮路由观察写入 skill_execution_audit（route_stage=ROUTING），统计失败不阻断业务。 */
@Component
@RequiredArgsConstructor
public class RoutingMetricsRecorder {

    private final AuditRuntime auditRuntime;
    private final ClockProvider clockProvider;

    public void record(RequestContext request, RoutingObservation observation, Instant startedAt) {
        RoutingMetrics metrics = new RoutingMetrics(
                observation.routeStage,
                observation.expectedInputMatched,
                observation.ruleMatched,
                observation.modelCalled,
                observation.modelName,
                observation.modelLatencyMs,
                observation.totalLatencyMs,
                observation.inputTokens,
                observation.outputTokens,
                observation.fallbackTarget,
                observation.fallbackReason,
                observation.clarificationRequired,
                observation.routeCandidateCount,
                observation.finalRouteSource,
                observation.runtimeEnabled,
                observation.responseStatus);
        SkillExecutionAuditRecord record = new SkillExecutionAuditRecord(
                0,
                request.traceId(),
                request.requestId(),
                request.resolvedDatabaseUserId(),
                request.conversationId(),
                AuditRuntime.mask(request.originalText()),
                "ROUTING",
                observation.decision,
                observation.relation,
                "[]",
                observation.skillCode,
                0,
                observation.actionCode,
                observation.riskLevel,
                "{}",
                "[]",
                "",
                "",
                false,
                null,
                "[]",
                "",
                "",
                observation.errorCode,
                observation.errorMessage,
                startedAt,
                clockProvider.now(),
                metrics);
        auditRuntime.record(record);
    }
}
