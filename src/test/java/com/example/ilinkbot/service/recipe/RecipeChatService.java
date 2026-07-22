package com.example.ilinkbot.service.recipe;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class RecipeChatServiceTest {


    @Autowired
    RecipeChatService recipeChatService;


    @Test
    void testChat(){


        String result =
                recipeChatService.handle(
                        """
                        今晚三个人吃饭，
                        预算100元，
                        冰箱有鸡蛋、番茄、半颗白菜，
                        不吃辣，
                        想吃两荤一素
                        """
                );


        System.out.println(result);

    }

}

