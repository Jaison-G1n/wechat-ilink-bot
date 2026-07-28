package com.example.ilinkbot.model.content.dto;

import java.util.List;

/** 重新生成草稿指定字段请求 */
public record DraftRegenerateRequest(
    List<String> fields,
    String additionalHint
) {
    public DraftRegenerateRequest {
        fields = fields == null ? List.of() : List.copyOf(fields);
    }
}
