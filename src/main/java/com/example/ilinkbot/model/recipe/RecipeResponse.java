package com.example.ilinkbot.model.recipe;


import lombok.Data;

import java.awt.*;
import java.util.List;


@Data
public class RecipeResponse {


    private List<MenuItem> menu;


    private List<String> missingIngredients;


}
