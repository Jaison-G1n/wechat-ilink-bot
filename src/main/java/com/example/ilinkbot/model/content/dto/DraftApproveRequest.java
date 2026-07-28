package com.example.ilinkbot.model.content.dto;

/** 审核草稿请求 */
public record DraftApproveRequest(
    boolean approved,
    String reviewComment
) {}
