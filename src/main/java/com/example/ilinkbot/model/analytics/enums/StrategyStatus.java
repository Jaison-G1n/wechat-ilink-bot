package com.example.ilinkbot.model.analytics.enums;

/** 内容策略状态 */
public enum StrategyStatus {
    ACTIVE("生效中"),
    ARCHIVED("已归档"),
    DRAFT("草稿");

    private final String description;

    StrategyStatus(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
