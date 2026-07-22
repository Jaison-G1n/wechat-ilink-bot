package com.example.ilinkbot.tool;


import com.example.ilinkbot.model.recipe.RecipeContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;


@SpringBootTest
class RecipeToolTest {


    @Autowired
    RecipeTool recipeTool;


    @Test
    void testTool(){

        RecipeContext context =
                recipeTool.getRecipeContext();


        System.out.println(context);

    }

}