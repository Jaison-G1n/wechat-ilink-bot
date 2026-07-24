package com.example.ilinkbot.model.recipe;

import lombok.Data;

import java.util.List;

@Data
public class UserRecipeRequest {

    private Integer peopleCount;
    private Double budget;
    private String taste;
    private String avoidFood;
    private String dishRequirement;
    private List<PantryItem> pantry;
    private List<String> excludedDishNames;
}
