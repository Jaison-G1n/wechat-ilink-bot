package com.example.ilinkbot.tool;


import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;


@Component
@RequiredArgsConstructor
public class RequirementTool {


    private final JdbcTemplate jdbcTemplate;



    @Tool(
            name = "save_cooking_requirement",
            description = """
                    保存用户做饭需求。

                    包括：
                    人数、
                    预算、
                    口味、
                    忌口、
                    菜品要求。

                    当用户表达做饭需求时调用。
                    """
    )
    public String saveCookingRequirement(

            Integer peopleCount,

            Double budget,

            String taste,

            String avoidFood,

            String dishRequirement

    ){


        jdbcTemplate.update(
                """
                INSERT INTO cooking_requirement
                (
                    people_count,
                    budget,
                    taste,
                    avoid_food,
                    dish_requirement
                )
                VALUES
                (?,?,?,?,?)
                """,

                peopleCount,
                budget,
                taste,
                avoidFood,
                dishRequirement
        );


        return "做饭需求保存成功";


    }




    @Tool(
            name="save_pantry_item",
            description="""
                保存用户冰箱里的食材。

                包括：
                食材名称
                数量
                """
    )
    public String savePantryItem(

            String name,

            String quantity

    ){

        jdbcTemplate.update(
                """
                INSERT INTO pantry_item
                (
                    name,
                    quantity
                )
                VALUES
                (?,?)
                """,

                name,
                quantity
        );


        return "食材保存成功";

    }

}