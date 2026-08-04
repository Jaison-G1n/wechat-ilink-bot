package com.example.ilinkbot.skill.api;

import java.util.Map;

/** 写操作执行前的预览（变更前后对比摘要）。 */
public record ActionPreview(
        String actionCode,
        String summary,
        Map<String, Object> before,
        Map<String, Object> after
) {
}
