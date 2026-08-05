package com.example.ilinkbot.service.conversation;

import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 晚餐做法提案执行：反序列化菜单并生成制作步骤。 */
@Component
@RequiredArgsConstructor
public class RecipeInstructionsFollowUpHandler implements FollowUpActionHandler {

    public static final String TYPE = "DINNER_RECIPE_INSTRUCTIONS";
    public static final String ACTION = "GENERATE_RECIPE_INSTRUCTIONS";

    private final RecipeService recipeService;
    private final ObjectMapper objectMapper;

    @Override
    public String followUpType() {
        return TYPE;
    }

    @Override
    public String execute(String userId, String actionName, String payloadJson) {
        try {
            RecipePlanResult plan = objectMapper.readValue(payloadJson, RecipePlanResult.class);
            return recipeService.generateInstructions(plan);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("recipe follow-up payload invalid", exception);
        }
    }
}
