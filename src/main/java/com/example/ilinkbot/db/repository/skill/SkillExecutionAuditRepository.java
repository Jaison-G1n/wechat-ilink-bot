package com.example.ilinkbot.db.repository.skill;

import com.example.ilinkbot.db.model.skill.SkillExecutionAuditRecord;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class SkillExecutionAuditRepository {

    private final NamedParameterJdbcTemplate jdbcTemplate;

    public long insert(SkillExecutionAuditRecord record) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO skill_execution_audit
                    (trace_id, request_id, user_id, conversation_id, original_text, route_type,
                     route_decision, relation, route_reason_codes, skill_code, skill_version,
                     action_code, risk_level, extracted_parameters, missing_fields, session_state,
                     preview_summary, confirmation_required, confirmation_result, called_services,
                     idempotency_key, execution_result, error_code, error_message, started_at, finished_at)
                VALUES
                    (:traceId, :requestId, :userId, :conversationId, :originalText, :routeType,
                     :routeDecision, :relation, :routeReasonCodes, :skillCode, :skillVersion,
                     :actionCode, :riskLevel, :extractedParameters, :missingFields, :sessionState,
                     :previewSummary, :confirmationRequired, :confirmationResult, :calledServices,
                     :idempotencyKey, :executionResult, :errorCode, :errorMessage, :startedAt, :finishedAt)
                RETURNING id
                """, params(record), Long.class);
    }

    private MapSqlParameterSource params(SkillExecutionAuditRecord record) {
        return new MapSqlParameterSource()
                .addValue("traceId", record.traceId())
                .addValue("requestId", nullToEmpty(record.requestId()))
                .addValue("userId", record.userId())
                .addValue("conversationId", nullToEmpty(record.conversationId()))
                .addValue("originalText", nullToEmpty(record.originalText()))
                .addValue("routeType", nullToEmpty(record.routeType()))
                .addValue("routeDecision", nullToEmpty(record.routeDecision()))
                .addValue("relation", nullToEmpty(record.relation()))
                .addValue("routeReasonCodes", record.routeReasonCodes() == null ? "[]" : record.routeReasonCodes())
                .addValue("skillCode", nullToEmpty(record.skillCode()))
                .addValue("skillVersion", record.skillVersion())
                .addValue("actionCode", nullToEmpty(record.actionCode()))
                .addValue("riskLevel", nullToEmpty(record.riskLevel()))
                .addValue("extractedParameters", record.extractedParameters() == null ? "{}" : record.extractedParameters())
                .addValue("missingFields", record.missingFields() == null ? "[]" : record.missingFields())
                .addValue("sessionState", nullToEmpty(record.sessionState()))
                .addValue("previewSummary", nullToEmpty(record.previewSummary()))
                .addValue("confirmationRequired", record.confirmationRequired() ? 1 : 0)
                .addValue("confirmationResult", nullToEmpty(record.confirmationResult()))
                .addValue("calledServices", record.calledServices() == null ? "[]" : record.calledServices())
                .addValue("idempotencyKey", nullToEmpty(record.idempotencyKey()))
                .addValue("executionResult", nullToEmpty(record.executionResult()))
                .addValue("errorCode", nullToEmpty(record.errorCode()))
                .addValue("errorMessage", nullToEmpty(record.errorMessage()))
                .addValue("startedAt", record.startedAt() == null ? Instant.now().toString() : record.startedAt().toString())
                .addValue("finishedAt", record.finishedAt() == null ? null : record.finishedAt().toString());
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
