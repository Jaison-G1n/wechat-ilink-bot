package com.example.ilinkbot.model.weekly;

import com.example.ilinkbot.model.nutrition.NutritionResult;
import com.example.ilinkbot.model.recipe.MenuItem;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 一周菜单中某一天的结构化结果。 */
public record WeeklyDayPlan(
        LocalDate date,
        List<MenuItem> menu,
        NutritionResult nutrition,
        BigDecimal calories
) {
    public WeeklyDayPlan {
        menu = menu == null ? List.of() : List.copyOf(menu);
    }
}
