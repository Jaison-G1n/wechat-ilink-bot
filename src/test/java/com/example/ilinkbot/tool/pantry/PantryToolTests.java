package com.example.ilinkbot.tool.pantry;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.tool.PantryTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class PantryToolTests {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final PantryTool tool = new PantryTool(new PantryService(), objectMapper);

    @Test
    void definitionsExposeGetAndUpdateOnlyWithStrictSchemas() {
        List<Map<String, Object>> definitions = tool.definitions();
        List<String> names = definitions.stream()
                .map(definition -> cast(definition.get("function")))
                .map(function -> function.get("name").toString())
                .toList();

        assertThat(names).containsExactly(PantryTool.GET_NAME, PantryTool.UPDATE_NAME);
        assertThat(names).doesNotContain(
                "recommend_recipes",
                "estimate_grocery_cost",
                "generate_shopping_list",
                "create_reminder"
        );

        Map<String, Object> getFunction = function(definitions, PantryTool.GET_NAME);
        Map<String, Object> getParameters = cast(getFunction.get("parameters"));
        assertThat(getParameters.get("type")).isEqualTo("object");
        assertThat(cast(getParameters.get("properties"))).isEmpty();
        assertThat(getParameters).doesNotContainKey("required");
        assertThat(getParameters.get("additionalProperties")).isEqualTo(false);

        Map<String, Object> updateFunction = function(definitions, PantryTool.UPDATE_NAME);
        Map<String, Object> updateParameters = cast(updateFunction.get("parameters"));
        Map<String, Object> updateProperties = cast(updateParameters.get("properties"));
        Map<String, Object> action = cast(updateProperties.get("action"));
        assertThat(stringList(updateParameters.get("required"))).containsExactly("action", "name");
        assertThat(stringList(action.get("enum"))).containsExactly("add", "set", "consume", "remove");
        assertThat(updateParameters.get("additionalProperties")).isEqualTo(false);

        assertThat(getFunction.get("description").toString())
                .contains("不推荐菜谱", "不估算价格", "不创建提醒");
        assertThat(updateFunction.get("description").toString())
                .contains("不推荐菜谱", "不估算价格", "不创建提醒");
    }

    @Test
    void executeUpdateParsesArgumentsSerializesResultAndKeepsUsersIsolated(CapturedOutput output) throws Exception {
        String json = tool.execute(
                PantryTool.UPDATE_NAME,
                "{\"action\":\"add\",\"name\":\"鸡蛋\",\"quantity\":6,\"unit\":\"个\"}",
                "user-1"
        );
        JsonNode root = objectMapper.readTree(json);

        assertThat(root.path("success").asBoolean()).isTrue();
        assertThat(root.path("operation").asText()).isEqualTo("add");
        assertThat(root.path("updatedItem").path("name").asText()).isEqualTo("鸡蛋");
        assertThat(root.path("updatedItem").path("quantity").decimalValue()).isEqualByComparingTo("6");
        assertThat(root.path("updatedItem").path("unit").asText()).isEqualTo("个");

        JsonNode userOneInventory = objectMapper.readTree(tool.execute(PantryTool.GET_NAME, "{}", "user-1"));
        JsonNode userTwoInventory = objectMapper.readTree(tool.execute(PantryTool.GET_NAME, "{}", "user-2"));
        assertThat(userOneInventory.path("items")).hasSize(1);
        assertThat(userTwoInventory.path("items")).isEmpty();
        assertThat(output).contains("Pantry tool execution result tool=update_pantry_item success=true operation=add errorCode=none");
        assertThat(output).doesNotContain("鸡蛋");
        assertThat(output).doesNotContain("\"quantity\":6");
    }

    @Test
    void executeGetRejectsArgumentsAndReturnsEmptyInventoryForNewUser() throws Exception {
        JsonNode empty = objectMapper.readTree(tool.execute(PantryTool.GET_NAME, "{}", "user-1"));
        JsonNode invalid = objectMapper.readTree(tool.execute(PantryTool.GET_NAME, "{\"name\":\"鸡蛋\"}", "user-1"));

        assertThat(empty.path("success").asBoolean()).isTrue();
        assertThat(empty.path("operation").asText()).isEqualTo("list");
        assertThat(empty.path("items")).isEmpty();
        assertThat(invalid.path("success").asBoolean()).isFalse();
        assertThat(invalid.path("errorCode").asText()).isEqualTo("INVALID_TOOL_ARGUMENTS");
    }

    @Test
    void executeRejectsMalformedJsonUnknownPropertiesAndMissingUser() throws Exception {
        JsonNode malformed = objectMapper.readTree(tool.execute(PantryTool.UPDATE_NAME, "{", "user-1"));
        JsonNode unknownProperty = objectMapper.readTree(tool.execute(
                PantryTool.UPDATE_NAME,
                "{\"action\":\"add\",\"name\":\"鸡蛋\",\"quantity\":1,\"unit\":\"个\",\"extra\":true}",
                "user-1"
        ));
        JsonNode missingUser = objectMapper.readTree(tool.execute(
                PantryTool.UPDATE_NAME,
                "{\"action\":\"add\",\"name\":\"鸡蛋\",\"quantity\":1,\"unit\":\"个\"}",
                null
        ));

        assertThat(malformed.path("success").asBoolean()).isFalse();
        assertThat(malformed.path("errorCode").asText()).isEqualTo("INVALID_TOOL_ARGUMENTS");
        assertThat(unknownProperty.path("errorCode").asText()).isEqualTo("INVALID_TOOL_ARGUMENTS");
        assertThat(missingUser.path("errorCode").asText()).isEqualTo("PANTRY_INTERNAL_ERROR");
    }

    @Test
    void supportsOnlyPantryToolNames() {
        assertThat(tool.supports(PantryTool.GET_NAME)).isTrue();
        assertThat(tool.supports(PantryTool.UPDATE_NAME)).isTrue();
        assertThat(tool.supports("get_weather")).isFalse();
        assertThat(tool.supports("recommend_recipes")).isFalse();
        assertThat(tool.supports("estimate_grocery_cost")).isFalse();
        assertThat(tool.supports("create_reminder")).isFalse();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cast(Object value) {
        return (Map<String, Object>) value;
    }

    private Map<String, Object> function(List<Map<String, Object>> definitions, String name) {
        return definitions.stream()
                .map(definition -> cast(definition.get("function")))
                .filter(function -> name.equals(function.get("name")))
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private List<String> stringList(Object value) {
        return (List<String>) value;
    }
}
