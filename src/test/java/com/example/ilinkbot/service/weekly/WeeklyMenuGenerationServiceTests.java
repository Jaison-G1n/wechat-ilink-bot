package com.example.ilinkbot.service.weekly;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

class WeeklyMenuGenerationServiceTests {

    @Test
    void fallsBackToACompleteSevenDayMenuWhenModelFails() {
        ChatModel chatModel = mock(ChatModel.class);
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
}
