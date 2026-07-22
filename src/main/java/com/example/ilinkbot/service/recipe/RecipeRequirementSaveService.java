package com.example.ilinkbot.service.recipe;

import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class RecipeRequirementSaveService {


    private final JdbcTemplate jdbcTemplate;



    public Long save(UserRecipeRequest request){


        jdbcTemplate.update(
                """
                insert into cooking_requirement
                (
                people_count,
                budget,
                taste,
                avoid_food,
                dish_requirement
                )
                values(?,?,?,?,?)
                """,

                request.getPeopleCount(),
                request.getBudget(),
                request.getTaste(),
                request.getAvoidFood(),
                request.getDishRequirement()
        );


        Long id =
                jdbcTemplate.queryForObject(
                        "select last_insert_rowid()",
                        Long.class
                );



        for(PantryItem item:request.getPantry()){


            jdbcTemplate.update(
                    """
                    insert into recipe_pantry
                    (
                    requirement_id,
                    name,
                    quantity
                    )
                    values(?,?,?)
                    """,

                    id,
                    item.getName(),
                    item.getQuantity()
            );

        }


        return id;

    }


}