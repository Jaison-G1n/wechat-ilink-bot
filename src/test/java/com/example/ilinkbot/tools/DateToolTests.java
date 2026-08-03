package com.example.ilinkbot.tools;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.model.date.DateResult;
import com.example.ilinkbot.service.date.DateService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class DateToolTests {
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void springAiGeneratesResolveDateSchema() throws Exception {
        ToolCallback callback = callback(new DateTool(mock(DateService.class)));
        JsonNode schema = objectMapper.readTree(callback.getToolDefinition().inputSchema());
        assertThat(callback.getToolDefinition().name()).isEqualTo(DateTool.NAME);
        assertThat(callback.getToolDefinition().description()).contains("禁止自行推算时间");
        assertThat(schema.path("properties").has("expression")).isTrue();
        assertThat(schema.path("required").toString()).contains("expression");
    }

    @Test
    void springAiCallbackParsesExpressionAndReturnsStructuredDate(CapturedOutput output) throws Exception {
        DateService dateService = mock(DateService.class);
        when(dateService.resolve("明天")).thenReturn(
                DateResult.success("明天", "2026-07-24", "08:00", "星期五", "Asia/Shanghai"));
        JsonNode result = objectMapper.readTree(
                callback(new DateTool(dateService)).call("{\"expression\":\"明天\"}"));
        assertThat(result.path("success").asBoolean()).isTrue();
        assertThat(result.path("date").asText()).isEqualTo("2026-07-24");
        assertThat(result.path("time").asText()).isEqualTo("08:00");
        assertThat(result.path("dayOfWeek").asText()).isEqualTo("星期五");
        verify(dateService).resolve("明天");
        assertThat(output).contains("Spring AI date tool completed success=true errorCode=none");
        // 日志时间戳可能恰好等于结果日期，因此只检查业务字段没有泄露输入和结果。
        assertThat(output).doesNotContain("expression=明天", "resultDate=2026-07-24");
    }

    @Test
    void runtimeFailureReturnsStructuredError() throws Exception {
        DateService dateService = mock(DateService.class);
        when(dateService.resolve("明天")).thenThrow(new IllegalStateException("secret"));
        JsonNode result = objectMapper.readTree(
                callback(new DateTool(dateService)).call("{\"expression\":\"明天\"}"));
        assertThat(result.path("success").asBoolean()).isFalse();
        assertThat(result.path("errorCode").asText()).isEqualTo("DATE_INTERNAL_ERROR");
    }

    /** 从真实 DateTool 对象生成 Spring AI 回调。 */
    private ToolCallback callback(DateTool tool) {
        return MethodToolCallbackProvider.builder().toolObjects(tool).build().getToolCallbacks()[0];
    }
}
