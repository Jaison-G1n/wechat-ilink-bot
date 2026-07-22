package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.pantry.PantryRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.service.pantry.PantryService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class PantryTool {

    public static final String GET_NAME = "get_pantry_items";
    public static final String UPDATE_NAME = "update_pantry_item";

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final PantryService pantryService;
    private final ObjectMapper objectMapper;

    public List<Map<String, Object>> definitions() {
        return List.of(getDefinition(), updateDefinition());
    }

    public boolean supports(String toolName) {
        return GET_NAME.equals(toolName) || UPDATE_NAME.equals(toolName);
    }

    public String execute(String toolName, String argumentsJson, String userId) {
        PantryResult result;
        try {
            result = switch (toolName) {
                case GET_NAME -> executeList(argumentsJson, userId);
                case UPDATE_NAME -> executeUpdate(argumentsJson, userId);
                default -> PantryResult.failure("unknown", "INVALID_TOOL_ARGUMENTS", "unsupported pantry tool");
            };
        } catch (JsonProcessingException exception) {
            result = PantryResult.failure("unknown", "INVALID_TOOL_ARGUMENTS", "tool arguments must be valid JSON");
        } catch (RuntimeException exception) {
            log.warn(
                    "Pantry tool execution failed tool={} exceptionType={}",
                    safeLogValue(toolName),
                    exception.getClass().getSimpleName()
            );
            log.debug("Pantry tool execution failure detail tool={}", safeLogValue(toolName), exception);
            result = PantryResult.failure("unknown", "PANTRY_INTERNAL_ERROR", "pantry tool execution failed");
        }

        log.info(
                "Pantry tool execution result tool={} success={} operation={} errorCode={}",
                safeLogValue(toolName),
                result.success(),
                safeLogValue(result.operation()),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none"
        );
        return toJson(result);
    }

    private PantryResult executeList(String argumentsJson, String userId) throws JsonProcessingException {
        Map<String, Object> arguments = objectMapper.readValue(
                StringUtils.hasText(argumentsJson) ? argumentsJson : "{}",
                MAP_TYPE
        );
        if (!arguments.isEmpty()) {
            return PantryResult.failure("list", "INVALID_TOOL_ARGUMENTS", "get_pantry_items does not accept arguments");
        }
        return pantryService.list(userId);
    }

    private PantryResult executeUpdate(String argumentsJson, String userId) throws JsonProcessingException {
        PantryRequest request = objectMapper.readValue(
                StringUtils.hasText(argumentsJson) ? argumentsJson : "{}",
                PantryRequest.class
        );
        return pantryService.update(userId, request);
    }

    private Map<String, Object> getDefinition() {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", new LinkedHashMap<>());
        parameters.put("additionalProperties", false);

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", GET_NAME);
        function.put(
                "description",
                "查询当前用户冰箱或食材库存中已有的食材、数量和单位。当用户询问冰箱里有什么、某种食材还有多少、现有食材是否足够时使用。本工具不推荐菜谱、不估算价格、不创建提醒。"
        );
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    private Map<String, Object> updateDefinition() {
        Map<String, Object> action = new LinkedHashMap<>();
        action.put("type", "string");
        action.put("enum", List.of("add", "set", "consume", "remove"));
        action.put("description", "add增加库存，set设置库存，consume消耗库存，remove删除食材记录");

        Map<String, Object> name = new LinkedHashMap<>();
        name.put("type", "string");
        name.put("description", "食材名称，例如鸡蛋、番茄、牛奶");

        Map<String, Object> quantity = new LinkedHashMap<>();
        quantity.put("type", "number");
        quantity.put("description", "操作数量；remove时可以省略");

        Map<String, Object> unit = new LinkedHashMap<>();
        unit.put("type", "string");
        unit.put("description", "计量单位，例如个、克、千克、颗、瓶、盒");

        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("action", action);
        properties.put("name", name);
        properties.put("quantity", quantity);
        properties.put("unit", unit);

        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        parameters.put("required", List.of("action", "name"));
        parameters.put("additionalProperties", false);

        Map<String, Object> function = new LinkedHashMap<>();
        function.put("name", UPDATE_NAME);
        function.put(
                "description",
                "新增、设置、消耗或删除当前用户的冰箱食材库存。本工具只维护食材事实库存，不推荐菜谱、不估算价格、不创建提醒。"
        );
        function.put("parameters", parameters);

        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    private String toJson(PantryResult result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("failed to serialize pantry tool result", exception);
        }
    }

    private String safeLogValue(String value) {
        if (!StringUtils.hasText(value)) {
            return "unknown";
        }
        String sanitized = value.replaceAll("[^A-Za-z0-9_.-]", "_");
        return sanitized.substring(0, Math.min(sanitized.length(), 80));
    }
}
