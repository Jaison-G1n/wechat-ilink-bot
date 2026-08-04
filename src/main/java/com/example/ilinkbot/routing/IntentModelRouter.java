package com.example.ilinkbot.routing;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.runtime.SkillRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 意图模型路由：仅当规则与 ExpectedInput 无法判定时调用；结果必须通过服务端二次校验。 */
@Component
@RequiredArgsConstructor
public class IntentModelRouter {

    private final SkillRegistry registry;
    private final IntentModelClient intentModelClient;
    private final SkillRuntimeProperties properties;

    public RouteDecision route(String text, List<String> candidateSkills) {
        if (!properties.isIntentModelEnabled()) {
            return RouteDecision.none();
        }
        IntentRouteResult model;
        try {
            model = intentModelClient.classify(text, candidateSkills == null ? List.of() : candidateSkills);
        } catch (RuntimeException exception) {
            return RouteDecision.none();
        }
        return validate(text, model);
    }

    /** 服务端二次校验：skillCode 存在、actionCode 属于 Skill、参数可反序列化、风险等级以 SkillMetadata 为准。 */
    private RouteDecision validate(String text, IntentRouteResult model) {
        if (model == null || model.skillCode() == null || model.actionCode() == null) {
            return RouteDecision.none();
        }
        Optional<SkillRegistry.SkillEntry> entry = registry.find(model.skillCode());
        if (entry.isEmpty() || !entry.get().supportsAction(model.actionCode())) {
            return RouteDecision.none();
        }
        Map<String, Object> parameters = model.parameters() == null ? Map.of() : model.parameters();
        try {
            entry.get().codec().fromParameters(parameters);
        } catch (RuntimeException exception) {
            return RouteDecision.none();
        }
        RiskLevel risk = entry.get().riskLevel(model.actionCode());
        return new RouteDecision(RouteType.SKILL, parseRelation(model.relation()), model.skillCode(),
                model.actionCode(), parameters, 50, risk, List.of("INTENT_MODEL"),
                model.modelConfidence() == null ? 0 : model.modelConfidence(),
                model.ambiguities() == null ? List.of() : model.ambiguities());
    }

    private RelationType parseRelation(String value) {
        if (value == null) {
            return RelationType.NEW_TOPIC;
        }
        try {
            return RelationType.valueOf(value.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            return RelationType.AMBIGUOUS;
        }
    }
}
