package com.example.ilinkbot.tool;


import com.example.ilinkbot.model.recipe.CookingRequirement;
import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.RecipeContext;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;


import java.util.List;


@Component
@RequiredArgsConstructor
public class RecipeTool {


    private final JdbcTemplate jdbcTemplate;


    @Tool(
            description = "根据用户做饭需求获取做饭上下文信息"
    )
    public RecipeContext getRecipeContext(){


        CookingRequirement requirement =
                getRequirement();


        List<PantryItem> pantry =
                getPantry();


        return new RecipeContext(

                requirement.getPeopleCount(),
                requirement.getBudget(),
                requirement.getTaste(),
                requirement.getAvoidFood(),
                requirement.getDishRequirement(),
                pantry
        );
    }



    private CookingRequirement getRequirement(){

        return jdbcTemplate.queryForObject(
                """
                select
                people_count,
                budget,
                taste,
                avoid_food,
                dish_requirement
                from cooking_requirement
                order by id desc
                limit 1
                """,

                (rs,rowNum)->{

                    CookingRequirement c =
                            new CookingRequirement();

                    c.setPeopleCount(
                            rs.getInt("people_count")
                    );

                    c.setBudget(
                            rs.getDouble("budget")
                    );

                    c.setTaste(
                            rs.getString("taste")
                    );

                    c.setAvoidFood(
                            rs.getString("avoid_food")
                    );

                    c.setDishRequirement(
                            rs.getString("dish_requirement")
                    );

                    return c;
                }
        );

    }



    private List<PantryItem> getPantry(){

        return jdbcTemplate.query(
                """
                select
                id,
                name,
                quantity
                from recipe_pantry
                order by id desc
                """,

                (rs,rowNum)->{

                    PantryItem item =
                            new PantryItem();

                    item.setId(
                            rs.getLong("id")
                    );

                    item.setName(
                            rs.getString("name")
                    );

                    item.setQuantity(
                            rs.getString("quantity")
                    );

                    return item;

                }
        );
    }

    @Tool(
            description = "根据用户做饭需求生成菜单"
    )
    public RecipeContext generateRecipe(UserRecipeRequest request){


        CookingRequirement requirement =
                getRequirement();


        List<PantryItem> pantry =
                getPantry();


        return new RecipeContext(

                requirement.getPeopleCount(),

                requirement.getBudget(),

                requirement.getTaste(),

                requirement.getAvoidFood(),

                requirement.getDishRequirement(),

                pantry
        );
    }

}