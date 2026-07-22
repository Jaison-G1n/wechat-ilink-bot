package com.example.ilinkbot.router;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class TextMessageRouterTest {


    @Autowired
    private TextMessageRouter router;


    @Test
    void testRecipeRoute(){


        TextRouteResult result =
                router.route(
                        "test-user",
                        "今晚三个人吃饭，预算100元，冰箱有鸡蛋番茄白菜，不吃辣"
                );


        System.out.println(result);

    }

}
