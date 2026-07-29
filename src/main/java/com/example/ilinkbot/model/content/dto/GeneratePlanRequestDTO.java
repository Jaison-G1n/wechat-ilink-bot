package com.example.ilinkbot.model.content.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record GeneratePlanRequestDTO(
    @NotBlank String planWeekStart,
    @NotNull Integer peopleCount,
    @NotNull Integer availableMinutes,
    Double budget,
    List<String> equipment,
    String location,
    String maxIntensity,
    String dietaryRestrictions,
    List<GeneratePlanRequest.IngredientItem> availableIngredients,
    @NotBlank String uniqueKey
) {
    public GeneratePlanRequestDTO {
        equipment = equipment == null ? List.of() : List.copyOf(equipment);
        availableIngredients = availableIngredients == null ? List.of() : List.copyOf(availableIngredients);
    }

    public GeneratePlanRequest toServiceRequest(String ilinkUserId) {
        return new GeneratePlanRequest(ilinkUserId, planWeekStart, peopleCount, availableMinutes,
                budget, equipment, location, maxIntensity, dietaryRestrictions,
                availableIngredients, uniqueKey);
    }
}
