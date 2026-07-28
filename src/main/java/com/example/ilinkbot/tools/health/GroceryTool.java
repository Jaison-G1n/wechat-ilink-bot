package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.grocery.GroceryCostResult;
import com.example.ilinkbot.model.grocery.Ingredient;
import com.example.ilinkbot.model.grocery.ShoppingItem;
import com.example.ilinkbot.model.grocery.ShoppingListResult;
import com.example.ilinkbot.service.grocery.GroceryService;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

/** 暴露给大模型的采购清单和本地价格估算工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GroceryTool {

    private final GroceryService groceryService;

    /** 根据菜谱需求和现有库存生成缺少食材。 */
    @Tool(name = "generate_shopping_list", description = "根据菜谱所需食材和现有库存生成实际采购清单。推荐菜单后、估算采购价格前调用；数量必须包含单位。")
    public ShoppingListResult generateShoppingList(
            @ToolParam(description = "菜谱需要的全部食材、数量和单位") List<Ingredient> requiredIngredients,
            @ToolParam(description = "冰箱或库存中现有的食材、数量和单位；没有库存时传空列表") List<Ingredient> availableIngredients
    ) {
        log.info("流程=采购工具 步骤=大模型调用生成采购清单工具");
        return groceryService.generateShoppingList(requiredIngredients, availableIngredients);
    }

    /** 对采购清单估价，并返回是否超过预算。 */
    @Tool(name = "estimate_grocery_cost", description = "使用本地模拟价格表估算采购清单总价，并判断是否超过预算。若超过预算，应让菜谱工具调整菜单，再重新生成采购清单并调用本工具。")
    public GroceryCostResult estimateGroceryCost(
            @ToolParam(description = "generateShoppingList 返回的采购项目") List<ShoppingItem> shoppingItems,
            @ToolParam(description = "本次采购预算，单位为人民币元，例如 100") BigDecimal budget
    ) {
        log.info("流程=采购工具 步骤=大模型调用采购估价工具 预算={}", budget);
        return groceryService.estimateCost(shoppingItems, budget);
    }
}
