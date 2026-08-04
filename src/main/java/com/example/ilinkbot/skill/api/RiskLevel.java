package com.example.ilinkbot.skill.api;

/** 风险分级：服务端唯一权威来源，模型输出不可覆盖。 */
public enum RiskLevel {
    READ,
    GENERATE,
    WRITE,
    DELETE,
    APPROVE,
    PUBLISH
}
