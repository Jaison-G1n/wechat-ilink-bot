package com.example.ilinkbot.model.blogger;

import com.fasterxml.jackson.annotation.JsonInclude;

/** 小红书 MCP 发布结果。MCP 当前版本通常只返回成功文本，publishedUrl 可能为空。 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record XiaohongshuPublishResult(
        boolean success,
        Long draftId,
        String status,
        String publishedUrl,
        String mcpResult,
        String errorCode,
        String errorMessage) {

    public static XiaohongshuPublishResult failure(String code, String message) {
        return new XiaohongshuPublishResult(false, null, null, null, null, code, message);
    }
}
