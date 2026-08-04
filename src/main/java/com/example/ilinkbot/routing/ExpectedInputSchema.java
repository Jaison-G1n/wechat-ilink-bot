package com.example.ilinkbot.routing;

import java.util.List;

/** Skill 等待的字段定义。 */
public record ExpectedInputSchema(
        String field,
        FieldType type,
        boolean required,
        String currency,
        String unit,
        List<String> enumValues,
        String question
) {
    public ExpectedInputSchema {
        enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
    }
}
