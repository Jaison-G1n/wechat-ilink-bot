package com.example.ilinkbot.model.analytics.enums;

/** 策略变更记录状态 */
public enum ChangeLogStatus {
    APPLIED("已应用"),
    ROLLED_BACK("已回滚"),
    PENDING("待处理");

    private final String description;

    ChangeLogStatus(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
