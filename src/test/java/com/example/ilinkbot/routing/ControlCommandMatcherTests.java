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
