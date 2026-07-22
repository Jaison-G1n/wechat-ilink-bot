package com.example.ilinkbot.service.recipe;


import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;



@SpringBootTest
class RecipeRequirementServiceTest {


    @Autowired
    RecipeRequirementService service;


    @Autowired
    RecipeRequirementSaveService saveService;



    @Test
    void testParse(){


        String message =
                """
                今晚三个人吃饭，
                预算100元，
                冰箱有鸡蛋、番茄、半颗白菜，
                一个人不吃辣，
                想吃两荤一素
                """;



        UserRecipeRequest request =
                service.parse(message);



        System.out.println(request);



        Long id =
                saveService.save(request);


        System.out.println(
                "保存id="+id
        );


    }

}