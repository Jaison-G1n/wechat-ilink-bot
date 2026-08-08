package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RuleBasedSkillRouterTests {

    private final RuleBasedSkillRouter router = new RuleBasedSkillRouter();

    @Test
    void routesDinnerWithPeopleAndBudget() {
        RouteDecision decision = router.classify("帮我按现有库存安排两人晚餐，预算100");
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("DINNER_BUDGET_PLANNING");
        assertThat(decision.actionCode()).isEqualTo("PLAN_DINNER_WITH_BUDGET");
        assertThat(decision.extractedParameters().get("peopleCount")).isEqualTo(2);
        assertThat(decision.extractedParameters().get("budget")).isEqualTo(100.0);
    }

    @Test
    void routesWorkoutRecordCompletionForJustFinished() {
        RouteDecision decision = router.classify("我刚跑完5公里");
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("WORKOUT_PLANNING");
        assertThat(decision.actionCode()).isEqualTo("RECORD_COMPLETION");
        assertThat(decision.riskLevel()).isEqualTo(com.example.ilinkbot.skill.api.RiskLevel.WRITE);
    }

    @Test
    void planAcceptanceRoutesToSaveDailyPlan() {
        assertThat(router.classify("就用这个计划").actionCode()).isEqualTo("SAVE_DAILY_PLAN");
        assertThat(router.classify("把这个计划设为目标").actionCode()).isEqualTo("SAVE_DAILY_PLAN");
        assertThat(router.classify("确认这个计划").actionCode()).isEqualTo("SAVE_DAILY_PLAN");
        assertThat(router.classify("设定今日运动目标").actionCode()).isEqualTo("SAVE_DAILY_PLAN");
    }

    @Test
    void routesHealthProfileView() {
        RouteDecision decision = router.classify("查看我的健康档案");
        assertThat(decision.skillCode()).isEqualTo("HEALTH_GOAL_PLANNING");
        assertThat(decision.actionCode()).isEqualTo("VIEW_PROFILE");
    }

    @Test
    void routesHealthProfileStatementWithoutModifyKeyword() {
        RouteDecision decision = router.classify("我身高175，体重70kg，男，21岁");
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("HEALTH_GOAL_PLANNING");
        assertThat(decision.actionCode()).isEqualTo("UPDATE_PROFILE");
        assertThat(decision.riskLevel()).isEqualTo(com.example.ilinkbot.skill.api.RiskLevel.WRITE);
        assertThat(decision.routeReasonCodes()).contains("HEALTH_PROFILE_STATEMENT");
    }

    @Test
    void routesGenderOrAgeOnlyProfileStatement() {
        assertThat(router.classify("我性别男，21岁").actionCode()).isEqualTo("UPDATE_PROFILE");
        assertThat(router.classify("我今年21岁").actionCode()).isEqualTo("UPDATE_PROFILE");
    }

    @Test
    void queryWithoutConcreteValuesIsNotForcedToUpdate() {
        RouteDecision decision = router.classify("我的身高体重正常吗");
        assertThat(decision.routeType()).isNotEqualTo(RouteType.SKILL);
    }

    @Test
    void routesLegacyWeatherReadOnly() {
        RouteDecision decision = router.classify("杭州明天会下雨吗");
        assertThat(decision.routeType()).isEqualTo(RouteType.LEGACY_DELEGATE);
        assertThat(decision.actionCode()).isEqualTo(LegacyIntentType.WEATHER_QUERY.name());
    }

    @Test
    void weeklyPublishingRoutesToWeeklyPublishSkill() {
        RouteDecision decision = router.classify("请重新生成一周健康菜单，预算100元，每天20:00定时发布到小红书");
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("WEEKLY_PUBLISH");
        assertThat(decision.actionCode()).isEqualTo("PREPARE_WEEKLY_PLAN");
        assertThat(decision.extractedParameters().get("budget")).isEqualTo(100.0);
        assertThat(decision.extractedParameters().get("publishTime")).isEqualTo("20:00");
    }

    @Test
    void weeklyPublishParsesFullWidthColonPublishTime() {
        RouteDecision decision = router.classify("请生成一周健康菜单，预算100元，每天20：00定时发布到小红书");
        assertThat(decision.skillCode()).isEqualTo("WEEKLY_PUBLISH");
        assertThat(decision.extractedParameters().get("publishTime")).isEqualTo("20:00");
    }

    @Test
    void weeklyCancelRoutesToWeeklyPublishSkill() {
        RouteDecision decision = router.classify("取消周计划发布");
        assertThat(decision.skillCode()).isEqualTo("WEEKLY_PUBLISH");
        assertThat(decision.actionCode()).isEqualTo("CANCEL_WEEKLY_PUBLISH");
        assertThat(router.classify("终止下周菜单发布").actionCode()).isEqualTo("CANCEL_WEEKLY_PUBLISH");
        assertThat(router.classify("停止本周发布").actionCode()).isEqualTo("CANCEL_WEEKLY_PUBLISH");
        assertThat(router.classify("取消").routeType()).isEqualTo(RouteType.NONE);
    }

    @Test
    void singleNoteEditRoutesToXiaohongshuPublishSkill() {
        RouteDecision title = router.classify("把标题改成减脂早餐");
        assertThat(title.skillCode()).isEqualTo("XIAOHONGSHU_PUBLISH");
        assertThat(title.actionCode()).isEqualTo("UPDATE_TITLE");
        assertThat(router.classify("重新生成标题").actionCode()).isEqualTo("REGENERATE_TITLE");
        assertThat(router.classify("看看草稿").actionCode()).isEqualTo("VIEW_NOTE");
    }

    @Test
    void ordinaryChatIsNotRouted() {
        assertThat(router.classify("你好呀").routeType()).isEqualTo(RouteType.NONE);
    }
}
