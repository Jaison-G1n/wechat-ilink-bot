package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.RecipeContext;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.service.pantry.PantryService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class RecipeTool {

    private static final String USER_ID_CONTEXT_KEY = "userId";
    private final PantryService pantryService;

    @Tool(description = "根据用户做饭需求获取做饭上下文信息")
    public RecipeContext getRecipeContext(ToolContext toolContext) {
        return buildContext(new UserRecipeRequest(), toolContext);
    }

    @Tool(description = "根据用户做饭需求生成菜单")
    public RecipeContext generateRecipe(UserRecipeRequest request, ToolContext toolContext) {
        return buildContext(request == null ? new UserRecipeRequest() : request, toolContext);
    }

    private RecipeContext buildContext(UserRecipeRequest request, ToolContext toolContext) {
        List<PantryItem> pantry = pantry(toolContext);
        return new RecipeContext(
                request.getPeopleCount(), request.getBudget(), request.getTaste(), request.getAvoidFood(),
                request.getDishRequirement(),
                pantry
        );
    }

    private List<PantryItem> pantry(ToolContext toolContext) {
        PantryResult result = pantryService.list(currentUserId(toolContext));
        if (!result.success() || result.items() == null) return List.of();
        return result.items().stream().map(item -> {
            PantryItem converted = new PantryItem();
            converted.setName(item.name());
            converted.setQuantity(item.quantity().stripTrailingZeros().toPlainString() + item.unit());
            return converted;
        }).toList();
    }

    private String currentUserId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) return null;
        Object value = toolContext.getContext().get(USER_ID_CONTEXT_KEY);
        return value == null ? null : value.toString();
    }
}
