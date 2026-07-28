package com.example.ilinkbot.tools.health;

import com.example.ilinkbot.model.nutrition.NutritionIngredient;
import com.example.ilinkbot.model.nutrition.NutritionRequest;
import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.service.nutrition.NutritionService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 暴露给 Spring AI 的食材营养估算工具。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NutritionTool {

    public static final String NAME = "calculate_meal_nutrition";

    private final NutritionService nutritionService;

    /** 根据食材克数计算整餐及每人份主要营养数据。 */
    @Tool(
            name = NAME,
            description = """
                    根据食材名称、数量和单位估算一顿饭的热量、蛋白质、脂肪、碳水和膳食纤维。
                    当用户需要检查一顿饭或一组食材的营养结构时调用。
                    食材单位应优先使用g或kg；个、碗、份、片等无稳定重量单位会一次性返回全部待补充克数的食材。
                    本工具只负责营养估算，不推荐菜单、不调整份量、不保存饮食记录，也不提供医疗诊断。
                    """
    )
    public NutritionResult calculateMealNutrition(
            @ToolParam(description = "食材列表；每项包含name、quantity和unit，unit优先使用g或kg")
            List<NutritionIngredient> ingredients,
            @ToolParam(required = false, description = "整份食材可供几人食用，省略时按1人计算")
            Integer servings
    ) {
        NutritionResult result;
        try {
            result = nutritionService.calculate(new NutritionRequest(ingredients, servings));
        } catch (RuntimeException exception) {
            log.warn("Nutrition tool execution failed exceptionType={}", exception.getClass().getSimpleName());
            log.debug("Nutrition tool execution failure detail", exception);
            result = NutritionResult.failure("NUTRITION_INTERNAL_ERROR", "nutrition tool execution failed");
        }
        log.info(
                "Spring AI nutrition tool completed success={} errorCode={} ingredientCount={}",
                result.success(),
                StringUtils.hasText(result.errorCode()) ? result.errorCode() : "none",
                ingredients == null ? 0 : ingredients.size()
        );
        return result;
    }
}
