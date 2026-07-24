package com.example.ilinkbot.service.recipe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

class RecipeRequirementServiceTests {

    @Test
    void parsesStructuredDinnerRequestLocallyWithoutCallingTheModel() {
        ChatModel chatModel = mock(ChatModel.class);
        RecipeRequirementService service = new RecipeRequirementService(chatModel);

        var result = service.parse("今晚三个人吃饭，预算100块，冰箱里有鸡蛋、番茄和半颗白菜。"
                + "有一个人不吃辣，想吃两荤一素，超预算就换便宜一点的菜，最后告诉我营养数据");

        assertThat(result.getPeopleCount()).isEqualTo(3);
        assertThat(result.getBudget()).isEqualTo(100.0);
        assertThat(result.getAvoidFood()).isEqualTo("不吃辣");
        assertThat(result.getDishRequirement()).contains("两荤一素", "营养数据");
        assertThat(result.getPantry()).extracting("name").containsExactly("鸡蛋", "番茄", "白菜");
        assertThat(result.getPantry().get(2).getQuantity()).isEqualTo("0.5颗");
        verifyNoInteractions(chatModel);
    }

    @Test
    void supportsArabicAndChinesePeopleCounts() {
        ChatModel chatModel = mock(ChatModel.class);
        RecipeRequirementService service = new RecipeRequirementService(chatModel);

        assertThat(service.parse("12个人吃饭").getPeopleCount()).isEqualTo(12);
        assertThat(service.parse("十二个人吃饭").getPeopleCount()).isEqualTo(12);
        verifyNoInteractions(chatModel);
    }
}
