package com.example.ilinkbot.model.recipe;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

@Data
@AllArgsConstructor
public class RecipeContext {


    private Integer peopleCount;


    private Double budget;


    private String taste;


    private String avoidFood;


    private String dishRequirement;


    private List<PantryItem> pantry;


}
