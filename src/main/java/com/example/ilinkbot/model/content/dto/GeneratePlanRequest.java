package com.example.ilinkbot.model.content.dto;

import java.util.List;

/** 生成周计划请求 */
public record GeneratePlanRequest(
    String ilinkUserId,
    String planWeekStart,
    Integer peopleCount,
    Integer availableMinutes,
    Double budget,
    List<String> equipment,
    String location,
    String maxIntensity,
    String dietaryRestrictions,
    List<IngredientItem> availableIngredients,
    String uniqueKey
) {
    public GeneratePlanRequest {
        equipment = equipment == null ? List.of() : List.copyOf(equipment);
        availableIngredients = availableIngredients == null ? List.of() : List.copyOf(availableIngredients);
    }

    public record IngredientItem(String name, String quantity, String unit) {}
}
