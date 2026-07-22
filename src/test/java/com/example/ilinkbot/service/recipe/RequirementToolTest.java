package com.example.ilinkbot.service.recipe;

import com.example.ilinkbot.tool.RequirementTool;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class RequirementToolTest {


    @Autowired
    RequirementTool requirementTool;


    @Test
    void testSave(){


        requirementTool.saveCookingRequirement(

                3,
                100.0,
                "家常菜",
                "辣",
                "两荤一素"

        );


        requirementTool.savePantryItem(
                "鸡蛋",
                "5个"
        );


    }

}