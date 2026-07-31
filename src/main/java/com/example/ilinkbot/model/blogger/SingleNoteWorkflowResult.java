package com.example.ilinkbot.model.blogger;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * 单篇测试笔记流程的结构化结果。
 * <p>模型只需要根据 status 组织用户可读话术，真正的发布动作仍由后端控制。</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SingleNoteWorkflowResult(
        boolean success,
        String operation,
        String status,
        Long draftId,
        String title,
        String body,
        List<String> topicTags,
        int mediaCount,
        String errorCode,
        String errorMessage) {

    public SingleNoteWorkflowResult {
        topicTags = topicTags == null ? List.of() : List.copyOf(topicTags);
    }

    public static SingleNoteWorkflowResult failure(String operation, String code, String message) {
        return new SingleNoteWorkflowResult(false, operation, "FAILED", null,
                null, null, List.of(), 0, code, message);
    }
}
