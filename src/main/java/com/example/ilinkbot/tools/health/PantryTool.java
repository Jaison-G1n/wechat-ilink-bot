package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.pantry.PantryRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.service.pantry.PantryService;
import com.example.ilinkbot.service.user.BotUserResolver;
import java.math.BigDecimal;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class PantryTool {
    public static final String GET_NAME = "get_pantry_items";
    public static final String UPDATE_NAME = "update_pantry_item";
    private final PantryService pantryService;
    private final BotUserResolver botUserResolver;

    @Tool(name = GET_NAME, description = "查询当前用户的食材库存事实；不推荐菜谱、不估算价格。")
    public PantryResult getPantryItems(ToolContext context) {
        try {
            return pantryService.listByDatabaseUserId(botUserResolver.requireDatabaseUserId(context));
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return PantryResult.failure("list", "USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            return PantryResult.failure("list", "PANTRY_INTERNAL_ERROR", "pantry query failed");
        }
    }

    @Tool(name = UPDATE_NAME, description = "增加、设置、消费或删除当前用户的食材库存。只允许确定性单位换算。")
    public PantryResult updatePantryItem(
            @ToolParam(description = "add、set、consume或remove") PantryAction action,
            @ToolParam(description = "食材名称") String name,
            @ToolParam(required = false, description = "数量；remove可省略") BigDecimal quantity,
            @ToolParam(required = false, description = "g、kg、ml、L或明确计数单位") String unit,
            ToolContext context) {
        String operation = action == null ? "unknown" : action.name();
        try {
            return pantryService.update(botUserResolver.requireDatabaseUserId(context),
                    new PantryRequest(operation, name, quantity, unit));
        } catch (BotUserResolver.UserContextRequiredException exception) {
            return PantryResult.failure(operation, "USER_CONTEXT_REQUIRED", exception.getMessage());
        } catch (RuntimeException exception) {
            return PantryResult.failure(operation, "PANTRY_INTERNAL_ERROR", "pantry update failed");
        }
    }

    public enum PantryAction { add, set, consume, remove }
}
