package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.RecipeContext;
import com.example.ilinkbot.model.recipe.RecipePlanResult;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.recipe.RecipeService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RecipeTool {

    public static final String NAME = "generate_recipe_plan";

    private final RecipeService recipeService;
    private final PantryService pantryService;
    private final BotUserResolver botUserResolver;

    @Tool(name = NAME, description = "根据明确人数、忌口、菜品要求和当前库存生成结构化计划菜单；不扣库存、不记录实际饮食。")
    public RecipePlanResult generateRecipe(
            @ToolParam(description = "菜单约束，不包含userId") UserRecipeRequest request,
            ToolContext context
    ) {
        try {
            List<PantryItem> pantry = pantry(botUserResolver.requireDatabaseUserId(context));
            return recipeService.generate(request, pantry, null);
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return RecipePlanResult.failure("USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            return RecipePlanResult.failure("RECIPE_INTERNAL_ERROR", "菜单规划暂不可用");
        }
    }

    /** Compatibility method retained for Java callers; it is not exposed as a Tool. */
    public RecipeContext getRecipeContext(UserRecipeRequest request, ToolContext context) {
        UserRecipeRequest effective = request == null ? new UserRecipeRequest() : request;
        List<PantryItem> pantry;
        try {
            pantry = pantry(botUserResolver.requireDatabaseUserId(context));
        } catch (RuntimeException exception) {
            pantry = List.of();
        }
        return new RecipeContext(
                effective.getPeopleCount(), effective.getBudget(), effective.getTaste(), effective.getAvoidFood(),
                effective.getDishRequirement(), pantry);
    }

    private List<PantryItem> pantry(long userId) {
        PantryResult result = pantryService.listByDatabaseUserId(userId);
        if (!result.success() || result.items() == null) return List.of();
        return result.items().stream().map(item -> {
            PantryItem converted = new PantryItem();
            converted.setName(item.name());
            converted.setQuantity(item.quantity().stripTrailingZeros().toPlainString() + item.unit());
            return converted;
        }).toList();
    }
}
