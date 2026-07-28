package com.example.ilinkbot.model.content.dto;

import com.example.ilinkbot.model.content.enums.ContentCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record DailyContentRequestDTO(
    @NotNull Long weeklyPlanId,
    @NotBlank String planDate,
    ContentCategory category,
    @NotBlank String uniqueKey
) {
    public GenerateContentRequest toServiceRequest(String ilinkUserId) {
        return new GenerateContentRequest(ilinkUserId, weeklyPlanId, planDate, category, uniqueKey);
    }
}
