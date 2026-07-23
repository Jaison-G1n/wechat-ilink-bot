package com.example.ilinkbot.service.file;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.file.FileFormat;
import com.example.ilinkbot.service.chat.ChatService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class FileContentPlanningServiceTests {
    @Test void parsesStructuredPlanReturnedByModel() throws Exception {
        ChatService chatService = mock(ChatService.class);
        when(chatService.planFile(anyString(), anyString())).thenReturn("""
                {"format":"XLSX","fileName":"进度表","title":"项目进度","author":"ClawBot",
                 "sections":[],"tables":[{"title":"任务","headers":["名称","状态"],"rows":[["文件功能","完成"]]}]}
                """);
        var plan = new FileContentPlanningService(chatService, new ObjectMapper()).plan("生成项目进度Excel表格");
        assertThat(plan.format()).isEqualTo(FileFormat.XLSX);
        assertThat(plan.fileName()).isEqualTo("进度表.xlsx");
        assertThat(plan.tables().getFirst().rows().getFirst()).containsExactly("文件功能", "完成");
    }
}
