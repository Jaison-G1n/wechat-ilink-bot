package com.example.ilinkbot.tool;

import com.example.ilinkbot.model.pantry.PantryRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.service.pantry.PantryService;
import java.math.BigDecimal;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Slf4j
@Component
@RequiredArgsConstructor
public class PantryTool {

    public static final String GET_NAME = "get_pantry_items";
    public static final String UPDATE_NAME = "update_pantry_item";

    private static final String USER_ID_CONTEXT_KEY = "userId";

    private final PantryService pantryService;

    @Tool(
            name = GET_NAME,
            description = "查询当前用户冰箱或食材库存中已有的食材、数量和单位。"
                    + "当用户询问冰箱里有什么、某种食材还有多少、现有食材是否足够时使用。"
                    + "本工具不推荐菜谱、不估算价格、不创建提醒。"
    )
    public PantryResult getPantryItems(ToolContext toolContext) {
        PantryResult result = safely(() -> pantryService.list(currentUserId(toolContext)), "list");
        logResult(GET_NAME, result);
        return result;
    }

    @Tool(
            name = UPDATE_NAME,
            description = "新增、设置、消耗或删除当前用户的冰箱食材库存。"
                    + "本工具只维护食材事实库存，不推荐菜谱、不估算价格、不创建提醒。"
    )
    public PantryResult updatePantryItem(
            @ToolParam(description = "库存操作：add增加、set设置、consume消耗、remove删除") PantryAction action,
            @ToolParam(description = "食材名称，例如鸡蛋、番茄、牛奶") String name,
            @ToolParam(required = false, description = "操作数量；remove时省略，其他操作必须大于0") BigDecimal quantity,
            @ToolParam(required = false, description = "计量单位，例如个、克、千克、颗、瓶、盒；remove时可省略") String unit,
            ToolContext toolContext
    ) {
        PantryRequest request = new PantryRequest(
                action == null ? null : action.name(),
                name,
                quantity,
                unit
        );
        PantryResult result = safely(
                () -> pantryService.update(currentUserId(toolContext), request),
                action == null ? "unknown" : action.name()
        );
        logResult(UPDATE_NAME, result);
        return result;
    }

    private PantryResult safely(Supplier<PantryResult> operation, String operationName) {
        try {
            return operation.get();
        } catch (RuntimeException exception) {
            log.warn(
                    "Pantry tool execution failed toolOperation={} exceptionType={}",
                    operationName,
                    exception.getClass().getSimpleName()
            );
            log.debug("Pantry tool execution failure detail toolOperation={}", operationName, exception);
            return PantryResult.failure(operationName, "PANTRY_INTERNAL_ERROR", "pantry tool execution failed");
        }
    }

    private String currentUserId(ToolContext toolContext) {
        if (toolContext == null || toolContext.getContext() == null) {
            return null;
        }
        Object value = toolContext.getContext().get(USER_ID_CONTEXT_KEY);
        return value == null ? null : value.toString();
    }

    private void logResult(String toolName, PantryResult result) {
        log.info(
                "Spring AI pantry tool completed tool={} success={} operation={} errorCode={}",
                toolName,
                result.success(),
                result.operation(),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none"
        );
    }

    public enum PantryAction {
        add,
        set,
        consume,
        remove
    }

}
