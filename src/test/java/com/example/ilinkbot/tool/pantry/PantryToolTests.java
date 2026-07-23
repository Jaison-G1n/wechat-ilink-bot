package com.example.ilinkbot.tool.pantry;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.tool.PantryTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class PantryToolTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PantryTool tool = new PantryTool(new PantryService());

    @Test
    void springAiGeneratesBothPantrySchemas() throws Exception {
        Map<String, ToolCallback> callbacks = callbacks(tool);

        assertThat(callbacks).containsOnlyKeys(PantryTool.GET_NAME, PantryTool.UPDATE_NAME);
        JsonNode getSchema = objectMapper.readTree(callbacks.get(PantryTool.GET_NAME).getToolDefinition().inputSchema());
        JsonNode updateSchema = objectMapper.readTree(callbacks.get(PantryTool.UPDATE_NAME).getToolDefinition().inputSchema());

        assertThat(getSchema.path("properties").isEmpty()).isTrue();
        assertThat(updateSchema.path("properties").has("action")).isTrue();
        assertThat(updateSchema.path("properties").has("name")).isTrue();
        assertThat(updateSchema.path("required").toString()).contains("action", "name");
        assertThat(updateSchema.path("required").toString()).doesNotContain("quantity", "unit");
        assertThat(updateSchema.path("properties").path("action").path("enum").toString())
                .contains("add", "set", "consume", "remove");
        assertThat(callbacks.get(PantryTool.GET_NAME).getToolDefinition().description())
                .contains("不推荐菜谱", "不估算价格", "不创建提醒");
    }

    @Test
    void springAiCallbacksUpdateAndListInventoryWithTrustedUserContext(CapturedOutput output) throws Exception {
        Map<String, ToolCallback> callbacks = callbacks(tool);
        ToolContext userOne = context("user-1");
        ToolContext userTwo = context("user-2");

        JsonNode update = objectMapper.readTree(callbacks.get(PantryTool.UPDATE_NAME).call(
                "{\"action\":\"add\",\"name\":\"鸡蛋\",\"quantity\":6,\"unit\":\"个\"}",
                userOne
        ));
        JsonNode userOneInventory = objectMapper.readTree(callbacks.get(PantryTool.GET_NAME).call("{}", userOne));
        JsonNode userTwoInventory = objectMapper.readTree(callbacks.get(PantryTool.GET_NAME).call("{}", userTwo));

        assertThat(update.path("success").asBoolean()).isTrue();
        assertThat(update.path("updatedItem").path("quantity").decimalValue()).isEqualByComparingTo("6");
        assertThat(userOneInventory.path("items")).hasSize(1);
        assertThat(userTwoInventory.path("items")).isEmpty();
        assertThat(output).contains("Spring AI pantry tool completed tool=update_pantry_item success=true");
        assertThat(output).doesNotContain("鸡蛋");
        assertThat(output).doesNotContain("user-1");
    }

    @Test
    void missingToolContextReturnsStructuredFailure() throws Exception {
        ToolCallback update = callbacks(tool).get(PantryTool.UPDATE_NAME);

        JsonNode result = objectMapper.readTree(update.call(
                "{\"action\":\"add\",\"name\":\"鸡蛋\",\"quantity\":1,\"unit\":\"个\"}",
                new ToolContext(Map.of("requestId", "request-1"))
        ));

        assertThat(result.path("success").asBoolean()).isFalse();
        assertThat(result.path("errorCode").asText()).isEqualTo("PANTRY_INTERNAL_ERROR");
    }

    @Test
    void serviceValidationStillRejectsInvalidConditionalArguments() throws Exception {
        ToolCallback update = callbacks(tool).get(PantryTool.UPDATE_NAME);

        JsonNode result = objectMapper.readTree(update.call(
                "{\"action\":\"consume\",\"name\":\"鸡蛋\"}",
                context("user-1")
        ));

        assertThat(result.path("success").asBoolean()).isFalse();
        assertThat(result.path("errorCode").asText()).isEqualTo("INVALID_QUANTITY");
    }

    private Map<String, ToolCallback> callbacks(PantryTool pantryTool) {
        return Arrays.stream(MethodToolCallbackProvider.builder()
                        .toolObjects(pantryTool)
                        .build()
                        .getToolCallbacks())
                .collect(Collectors.toMap(
                        callback -> callback.getToolDefinition().name(),
                        Function.identity()
                ));
    }

    private ToolContext context(String userId) {
        return new ToolContext(Map.of("userId", userId));
    }
}
