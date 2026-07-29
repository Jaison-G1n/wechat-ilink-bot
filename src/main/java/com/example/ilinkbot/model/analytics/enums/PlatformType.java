package com.example.ilinkbot.model.analytics.enums;

/** 平台类型枚举 */
public enum PlatformType {
    XIAOHONGSHU("小红书"),
    DOUYIN("抖音"),
    WECHAT_MOMENTS("微信朋友圈"),
    BILIBILI("B站"),
    OTHER("其他");

    private final String description;

    PlatformType(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
