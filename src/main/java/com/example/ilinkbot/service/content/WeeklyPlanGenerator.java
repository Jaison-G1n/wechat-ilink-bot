package com.example.ilinkbot.service.content;

import com.example.ilinkbot.model.content.dto.WeeklyContentPlan;

/** 周内容计划结构化生成抽象，测试可 mock。 */
public interface WeeklyPlanGenerator {

    WeeklyContentPlan generate(WeeklyContentInput input);

    record WeeklyContentInput(
            String weekStart,
            String goal,
            java.util.List<String> workoutDays,
            java.util.List<String> excludedTopics
    ) {
    }
}
