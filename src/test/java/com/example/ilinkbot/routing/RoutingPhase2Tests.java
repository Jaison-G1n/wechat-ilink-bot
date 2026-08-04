package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RoutingPhase2Tests {

    private final RuleBasedSkillRouter router = new RuleBasedSkillRouter();

    @Test
    void routesMemoryExpressions() {
        assertThat(router.classify("记住我不吃辣").skillCode()).isEqualTo("USER_PREFERENCE_MEMORY");
        assertThat(router.classify("忘掉我不吃辣").actionCode()).isEqualTo("FORGET_PREFERENCE");
        assertThat(router.classify("你记得我什么").actionCode()).isEqualTo("LIST_MEMORIES");
    }

    @Test
    void routesContentSkills() {
        assertThat(router.classify("帮我安排一周的内容计划").skillCode())
                .isEqualTo("WEEKLY_HEALTH_CONTENT");
        assertThat(router.classify("根据周计划生成今天的小红书笔记").skillCode())
                .isEqualTo("CONTENT_DRAFT_PIPELINE");
        assertThat(router.classify("查看草稿").actionCode()).isEqualTo("VIEW_DRAFT");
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
