package com.example.ilinkbot.skill.impl;

import com.example.ilinkbot.model.grocery.GroceryCostResult;
import org.springframework.stereotype.Component;

/** 预算校验：超预算返回调整反馈；最多调整次数与指纹停止由 DinnerBudgetPlanningSkill 控制。 */
@Component
public class BudgetValidator {

    public record BudgetValidation(boolean withinBudget, String feedback, GroceryCostResult cost) {
    }

    public BudgetValidation validate(GroceryCostResult cost, Double budget) {
        if (budget == null || cost == null) {
            return new BudgetValidation(true, null, cost);
        }
        if (cost.success() && !cost.withinBudget()) {
            return new BudgetValidation(false,
                    "预计采购价超出预算" + cost.overBudgetAmount() + "元，请替换昂贵食材并保持菜品数量和忌口要求", cost);
        }
        return new BudgetValidation(true, null, cost);
    }
}
