package com.example.ilinkbot.service.recipe;


import com.example.ilinkbot.intent.LargeLanguageModelIntentDetector;
import com.example.ilinkbot.intent.SemanticTextIntent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;


@SpringBootTest
class LargeLanguageModelIntentDetectorTest {


    @Autowired
    private LargeLanguageModelIntentDetector detector;


    @Test
    void testRecipeIntent(){


        SemanticTextIntent intent =
                detector.detect(
                        "今晚三个人吃饭，预算100元，冰箱有鸡蛋番茄白菜，不吃辣"
                );


        System.out.println(intent);

    }

}
