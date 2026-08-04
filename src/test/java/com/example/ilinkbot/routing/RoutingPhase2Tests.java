package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoutingPhase2Tests {

    private final RuleBasedSkillRouter router = new RuleBasedSkillRouter();

    @Test
    void routesContentSkills() {
        assertThat(router.classify("帮我安排一周的内容计划").skillCode())
                .isEqualTo("WEEKLY_HEALTH_CONTENT");
        assertThat(router.classify("根据周计划生成今天的小红书笔记").skillCode())
                .isEqualTo("WEEKLY_HEALTH_CONTENT");
        assertThat(router.classify("根据周计划生成今天的小红书笔记").actionCode())
                .isEqualTo("CREATE_DRAFT_FROM_DAY_PLAN");
        assertThat(router.classify("查看草稿").skillCode()).isEqualTo("WEEKLY_HEALTH_CONTENT");
        assertThat(router.classify("查看草稿").actionCode()).isEqualTo("VIEW_DRAFT");
        assertThat(router.classify("修改标题").actionCode()).isEqualTo("UPDATE_TITLE");
        assertThat(router.classify("重新生成标题").actionCode()).isEqualTo("REGENERATE_TITLE");
        assertThat(router.classify("批准草稿").actionCode()).isEqualTo("APPROVE_DRAFT");
        assertThat(router.classify("驳回草稿").actionCode()).isEqualTo("REJECT_DRAFT");
    }

    @Test
    void publishDraftRequestRoutesToPublishSkill() {
        RouteDecision decision = router.classify("把草稿发到小红书");
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("XIAOHONGSHU_PUBLISH");
        assertThat(decision.actionCode()).isEqualTo("PREPARE_NOTE");
    }
}
