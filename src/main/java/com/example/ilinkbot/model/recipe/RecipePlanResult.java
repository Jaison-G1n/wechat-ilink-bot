package com.example.ilinkbot.model.recipe;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record RecipePlanResult(
        boolean success,
        List<MenuItem> menu,
        List<String> missingIngredients,
        String errorCode,
        String errorMessage
) {
    public RecipePlanResult {
        menu = menu == null ? List.of() : List.copyOf(menu);
        missingIngredients = missingIngredients == null ? List.of() : List.copyOf(missingIngredients);
    }

    public static RecipePlanResult success(List<MenuItem> menu, List<String> missing) {
        return new RecipePlanResult(true, menu, missing, null, null);
    }

    public static RecipePlanResult failure(String code, String message) {
        return new RecipePlanResult(false, List.of(), List.of(), code, message);
    }
}
