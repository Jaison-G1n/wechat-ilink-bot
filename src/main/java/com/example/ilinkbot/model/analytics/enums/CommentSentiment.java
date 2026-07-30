package com.example.ilinkbot.model.analytics.enums;

/** 评论情感分类 */
public enum CommentSentiment {
    POSITIVE("积极"),
    NEUTRAL("中性"),
    NEGATIVE("消极");

    private final String description;

    CommentSentiment(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}
