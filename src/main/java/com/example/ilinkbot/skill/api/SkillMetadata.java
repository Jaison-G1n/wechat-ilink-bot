package com.example.ilinkbot.skill.api;

import java.util.Map;

/** Skill 元数据：actionCode → 风险等级由服务端声明，是风险判断的唯一权威来源。 */
public record SkillMetadata(
        String code,
        String name,
        String description,
        Map<String, RiskLevel> actionRiskLevels
) {
    public RiskLevel riskLevel(String actionCode) {
        return actionRiskLevels.get(actionCode);
    }

    public boolean supportsAction(String actionCode) {
        return actionCode != null && actionRiskLevels.containsKey(actionCode);
    }
}
