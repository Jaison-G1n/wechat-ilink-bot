package com.example.ilinkbot.skill.api;

import java.util.Map;

/** 引导用户进入下一步的建议动作。 */
public record NextAction(
        String code,
        String description,
        Map<String, Object> parameters
) {
}
