package com.example.ilinkbot.skill.api;

/** 统一 Skill 执行结果状态。 */
public enum SkillStatus {
    READY,
    NEEDS_INPUT,
    NEEDS_CONFIRMATION,
    EXECUTING,
    SUCCEEDED,
    REJECTED,
    FAILED,
    CANCELLED,
    PAUSED,
    EXPIRED
}
