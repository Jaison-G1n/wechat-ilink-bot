package com.example.ilinkbot.model.recipe;

import lombok.Data;

import java.util.List;

@Data
public class MenuItem {

    private String name;
    private String type;
    private List<PlannedIngredient> ingredients;
    private Double price;
}
