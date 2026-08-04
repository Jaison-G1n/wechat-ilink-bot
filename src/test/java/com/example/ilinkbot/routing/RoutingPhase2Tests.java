package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoutingPhase2Tests {

    private final RuleBasedSkillRouter router = new RuleBasedSkillRouter();

    @Test
    void routesWeeklyPublishSkill() {
        RouteDecision prepare = router.classify("帮我安排一周菜单，3个人，预算700，从2026-08-03开始");
        assertThat(prepare.skillCode()).isEqualTo("WEEKLY_PUBLISH");
        assertThat(prepare.actionCode()).isEqualTo("PREPARE_WEEKLY_PLAN");
        assertThat(router.classify("查看周计划发布状态").actionCode()).isEqualTo("VIEW_WEEKLY_STATUS");
        assertThat(router.classify("调整周计划，周三改成鸡胸肉").actionCode()).isEqualTo("ADJUST_WEEKLY_PLAN");
    }

    @Test
    void publishDraftRequestRoutesToPublishSkill() {
        RouteDecision decision = router.classify("把草稿发到小红书");
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("XIAOHONGSHU_PUBLISH");
        assertThat(decision.actionCode()).isEqualTo("PREPARE_NOTE");
    }

    @Test
    void singleNoteEditRoutesToPublishSkill() {
        RouteDecision title = router.classify("把标题改成减脂早餐");
        assertThat(title.skillCode()).isEqualTo("XIAOHONGSHU_PUBLISH");
        assertThat(title.actionCode()).isEqualTo("UPDATE_TITLE");
        assertThat(router.classify("重新生成正文").actionCode()).isEqualTo("REGENERATE_BODY");
        assertThat(router.classify("查看草稿").actionCode()).isEqualTo("VIEW_NOTE");
    }
}
