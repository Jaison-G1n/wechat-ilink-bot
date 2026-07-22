package com.example.ilinkbot.service.recipe;


import com.example.ilinkbot.model.recipe.UserRecipeRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;



@Service
@RequiredArgsConstructor
public class RecipeRequirementService {


    private final ChatClient chatClient;


    private final ObjectMapper objectMapper;



    public UserRecipeRequest parse(String message){


        String prompt = """

        你是一个做饭需求解析助手。

        从用户输入中提取做饭信息。

        返回JSON，不要解释。


        JSON格式:

        {
          "peopleCount":0,
          "budget":0,
          "taste":"",
          "avoidFood":"",
          "dishRequirement":"",
          "pantry":[
             {
              "name":"",
              "quantity":""
             }
          ]
        }


        用户输入:

        %s

        """.formatted(message);


        String result =
                chatClient
                        .prompt()
                        .user(prompt)
                        .call()
                        .content();


// 去掉markdown代码块
        result = cleanJson(result);



        try{

            return objectMapper.readValue(
                    result,
                    UserRecipeRequest.class
            );


        }catch(Exception e){

            throw new RuntimeException(
                    "解析用户做饭需求失败",
                    e
            );
        }

    }

    private String cleanJson(String result){


        if(result == null){
            throw new RuntimeException(
                    "LLM返回为空"
            );
        }


        result = result.trim();



        if(result.startsWith("```")){


            // 去掉第一行 ```json
            result =
                    result.replaceFirst(
                            "^```[a-zA-Z]*\\s*",
                            ""
                    );


            // 去掉最后 ```
            result =
                    result.replaceFirst(
                            "```$",
                            ""
                    );

        }


        return result.trim();

    }

}