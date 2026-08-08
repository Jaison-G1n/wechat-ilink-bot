package com.example.ilinkbot.service.weekly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.recipe.PantryItem;
import com.example.ilinkbot.model.weekly.WeeklyMenuGenerationResult;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

class WeeklyMenuGenerationServiceTests {

    @Test
    void fallsBackToACompleteSevenDayMenuWhenModelFails() {
        ChatModel chatModel = mock(ChatModel.class);
        stubOptions(chatModel);
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("model timeout"));

        WeeklyMenuGenerationService service = new WeeklyMenuGenerationService(chatModel);
        var result = service.generate(LocalDate.of(2026, 8, 3), 1,
                new BigDecimal("200"), "不吃辣", List.of());

        assertThat(result.success()).isTrue();
        assertThat(result.days()).hasSize(7);
        assertThat(result.days().get(0).date()).isEqualTo(LocalDate.of(2026, 8, 3));
        assertThat(result.days().get(6).date()).isEqualTo(LocalDate.of(2026, 8, 9));
        assertThat(result.days()).allSatisfy(day -> assertThat(day.menu()).isNotEmpty());
    }

    @Test
    void promptIncludesExplicitJsonStructureExampleWithZeroPaddedDates() {
        ChatModel chatModel = mock(ChatModel.class);
        stubOptions(chatModel);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            assertThat(prompt.getContents())
                    .contains("必须返回如下结构的 JSON")
                    .contains("\"date\": \"2026-08-03\"")
                    .contains("\"quantity\": 200")
                    .contains("月日必须补零");
            throw new RuntimeException("captured");
        });

        WeeklyMenuGenerationService service = new WeeklyMenuGenerationService(chatModel);
        var result = service.generate(LocalDate.of(2026, 8, 3), 1,
                new BigDecimal("200"), "不吃辣", List.of());

        assertThat(result.success()).isTrue();
    }

    @Test
    void promptRequiresPrioritizingPantryItems() {
        ChatModel chatModel = mock(ChatModel.class);
        stubOptions(chatModel);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0);
            assertThat(prompt.getContents())
                    .contains("已有食材（必须优先使用）")
                    .contains("硬约束")
                    .contains("不得生成完全脱离库存的菜单")
                    .contains("鸡胸肉 1400g");
            throw new RuntimeException("captured");
        });

        WeeklyMenuGenerationService service = new WeeklyMenuGenerationService(chatModel);
        var result = service.generate(LocalDate.of(2026, 8, 3), 1,
                new BigDecimal("200"), "不吃辣", List.of(pantryItem("鸡胸肉", "1400g")));

        assertThat(result.success()).isTrue();
    }

    @Test
    void regeneratesOnceWhenMajorPantryItemIsUnused() {
        ChatModel chatModel = mock(ChatModel.class);
        stubOptions(chatModel);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(chatResponse(menuJson("鸡蛋", "番茄", "白菜")))
                .thenReturn(chatResponse(menuJson("鸡胸肉", "西兰花", "番茄")));

        WeeklyMenuGenerationService service = new WeeklyMenuGenerationService(chatModel);
        var result = service.generate(LocalDate.of(2026, 8, 3), 1,
                new BigDecimal("200"), "不吃辣",
                List.of(pantryItem("鸡胸肉", "1400g"), pantryItem("西兰花", "1100g")));

        assertThat(result.success()).isTrue();
        assertThat(ingredientNames(result)).anyMatch(name -> name.contains("鸡胸肉"));

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        assertThat(captor.getAllValues().get(1).getContents()).contains("没有使用库存食材");
    }

    @Test
    void doesNotRepairWhenAllMajorPantryItemsAreUsed() {
        ChatModel chatModel = mock(ChatModel.class);
        stubOptions(chatModel);
        when(chatModel.call(any(Prompt.class))).thenReturn(chatResponse(menuJson("鸡胸肉", "西兰花", "白菜")));

        WeeklyMenuGenerationService service = new WeeklyMenuGenerationService(chatModel);
        var result = service.generate(LocalDate.of(2026, 8, 3), 1,
                new BigDecimal("200"), "不吃辣",
                List.of(pantryItem("鸡胸肉", "1400g"), pantryItem("西兰花", "1100g")));

        assertThat(result.success()).isTrue();
        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    private PantryItem pantryItem(String name, String quantity) {
        PantryItem item = new PantryItem();
        item.setName(name);
        item.setQuantity(quantity);
        return item;
    }

    private ChatResponse chatResponse(String content) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(content))));
    }

    private void stubOptions(ChatModel chatModel) {
        when(chatModel.getOptions()).thenReturn(OpenAiChatOptions.builder().model("test-model").build());
    }

    private List<String> ingredientNames(WeeklyMenuGenerationResult result) {
        return result.days().stream()
                .flatMap(day -> day.menu().stream())
                .flatMap(menu -> menu.getIngredients().stream())
                .map(ingredient -> ingredient.name())
                .toList();
    }

    /** 构造完整七天菜单 JSON，每天 2-4 道菜，每道菜都使用给定食材。 */
    private String menuJson(String... ingredientNames) {
        StringBuilder json = new StringBuilder("{\"days\":[");
        for (int day = 0; day < 7; day++) {
            if (day > 0) {
                json.append(',');
            }
            String date = LocalDate.of(2026, 8, 3).plusDays(day).toString();
            json.append("{\"date\":\"").append(date).append("\",\"menu\":[");
            int dishCount = ingredientNames.length == 1 ? 2 : 1;
            for (int dish = 0; dish < dishCount; dish++) {
                if (dish > 0) {
                    json.append(',');
                }
                json.append("{\"name\":\"菜").append(day).append("-").append(dish)
                        .append("\",\"type\":\"荤菜\",\"ingredients\":[");
                for (int ingredient = 0; ingredient < ingredientNames.length; ingredient++) {
                    if (ingredient > 0) {
                        json.append(',');
                    }
                    json.append("{\"name\":\"").append(ingredientNames[ingredient])
                            .append("\",\"quantity\":200,\"unit\":\"克\"}");
                }
                json.append("]}");
            }
            json.append("]}");
        }
        json.append("]}");
        return json.toString();
    }
}
