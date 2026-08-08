package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ControlCommandMatcherTests {

    private final ControlCommandMatcher matcher = new ControlCommandMatcher();

    @Test
    void explicitSemanticConfirmationIsDetected() {
        assertThat(matcher.match("确认记录跑步").type()).isEqualTo(ControlCommandType.CONFIRM);
        assertThat(matcher.match("确认记录跑步").actionKeyword()).contains("记录跑步");
        assertThat(matcher.match("我确认修改目标").type()).isEqualTo(ControlCommandType.CONFIRM);
        assertThat(matcher.match("同意").type()).isEqualTo(ControlCommandType.CONFIRM);
    }

    @Test
    void explicitConfirmationInsideFrustratedSentenceIsStillDetected() {
        ControlCommand command = matcher.match("你到底在干嘛啊，能不能修好啊确认记录运动");
        assertThat(command.type()).isEqualTo(ControlCommandType.CONFIRM);
        assertThat(command.actionKeyword()).contains("记录运动");
    }

    @Test
    void nonConfirmQuestionsAreNotTreatedAsConfirmation() {
        assertThat(matcher.match("请确认一下明天的安排").type()).isEqualTo(ControlCommandType.NONE);
        assertThat(matcher.match("到底确认了没有").type()).isEqualTo(ControlCommandType.NONE);
    }

    @Test
    void planAcceptanceIsNotConsumedAsPendingConfirmation() {
        // “确认这个计划”是采纳刚生成计划的意图，交给规则路由走 SAVE_DAILY_PLAN，不能消费待确认操作。
        assertThat(matcher.match("确认这个计划").type()).isEqualTo(ControlCommandType.NONE);
        assertThat(matcher.match("确认计划").type()).isEqualTo(ControlCommandType.NONE);
        // “确认发布计划”这类对发布操作的确认仍是显式确认。
        assertThat(matcher.match("确认发布计划").type()).isEqualTo(ControlCommandType.CONFIRM);
    }

    @Test
    void vagueAffirmationIsNotAHighRiskConfirmation() {
        assertThat(matcher.match("好").type()).isEqualTo(ControlCommandType.NONE);
        assertThat(matcher.match("可以").type()).isEqualTo(ControlCommandType.NONE);
        assertThat(matcher.match("行").type()).isEqualTo(ControlCommandType.NONE);
        assertThat(matcher.match("好的").type()).isEqualTo(ControlCommandType.NONE);
    }

    @Test
    void cancelPauseResumeRestartStatusAreDetectedLocally() {
        assertThat(matcher.match("取消").type()).isEqualTo(ControlCommandType.CANCEL);
        assertThat(matcher.match("暂停").type()).isEqualTo(ControlCommandType.PAUSE);
        assertThat(matcher.match("继续刚才的任务").type()).isEqualTo(ControlCommandType.RESUME);
        assertThat(matcher.match("重新开始").type()).isEqualTo(ControlCommandType.RESTART);
        assertThat(matcher.match("查看当前任务").type()).isEqualTo(ControlCommandType.STATUS);
    }
}
