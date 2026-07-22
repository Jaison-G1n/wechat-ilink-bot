package com.example.ilinkbot.service.recipe;

import com.example.ilinkbot.model.recipe.RecipeContext;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.example.ilinkbot.tool.RecipeTool;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RecipeChatService {

    private final ChatClient chatClient;
    private final RecipeRequirementService requirementService;
    private final RecipeRequirementSaveService recipeRequirementSaveService;

    private final RecipeTool recipeTool;


    public String handle(String message){


        UserRecipeRequest request =
                requirementService.parse(message);


        recipeRequirementSaveService.save(request);


        RecipeContext context =
                recipeTool.generateRecipe(request);


        return chatClient
                .prompt()
                .user("""
            
            根据下面做饭需求生成菜单:

            %s


            要求:
            - 菜名
            - 所需食材
            - 预算控制
            - 做法建议
            
            """.formatted(context))
                .call()
                .content();

    }

}
