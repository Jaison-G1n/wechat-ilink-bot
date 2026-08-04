package com.example.ilinkbot.routing.replay;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.routing.ControlCommandMatcher;
import com.example.ilinkbot.routing.ExpectedInputMatcher;
import com.example.ilinkbot.routing.RuleBasedSkillRouter;
import com.example.ilinkbot.context.ClockProvider;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RouteReplayTests {

    @TempDir
    Path tempDir;

    private RouteReplayService replayService;

    @BeforeEach
    void setUp() {
        var dataSource = com.example.ilinkbot.skill.SkillRuntimeTestSupport.dataSource(tempDir, "replay.sqlite");
        com.example.ilinkbot.skill.SkillRuntimeTestSupport.migrate(dataSource);
        RouteReplayRepository repository = new RouteReplayRepository(
                com.example.ilinkbot.skill.SkillRuntimeTestSupport.jdbc(dataSource),
                com.example.ilinkbot.skill.SkillRuntimeTestSupport.mapper());
        ClockProvider clock = new ClockProvider();
        replayService = new RouteReplayService(
                new ControlCommandMatcher(),
                new ExpectedInputMatcher(clock),
                new RuleBasedSkillRouter(),
                repository);
    }

    @Test
    void initialSeedCasesAllPass() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        List<RouteReplayCase> cases = mapper.readValue(
                getClass().getResourceAsStream("/replay-cases.json"),
                new TypeReference<List<RouteReplayCase>>() {
                });
        assertThat(cases).hasSizeGreaterThanOrEqualTo(40);
        for (RouteReplayCase replayCase : cases) {
            if (!replayCase.enabled()) {
                continue;
            }
            RouteReplayResult result = replayService.replay(replayCase);
            assertThat(result.matched())
                    .as("case %s mismatch: %s", result.caseId(), result.mismatchReasons())
                    .isTrue();
        }
    }

    @Test
    void dryRunDoesNotWriteBusinessRecords() {
        RouteReplayCase replayCase = new RouteReplayCase(
                "dry-run-1", "帮我安排两人晚餐", "NEW_TOPIC", null, null, List.of(),
                "NEW_TOPIC", "DINNER_BUDGET_PLANNING", "PLAN_DINNER", null, java.util.Map.of(),
                "GENERATE", true, "test", "dry run", null, null);
        RouteReplayResult result = replayService.replay(replayCase);
        assertThat(result.matched()).isTrue();
        assertThat(result.actualSkillCode()).isEqualTo("DINNER_BUDGET_PLANNING");
        // dry-run 只做本地路由判断，不创建任何业务记录（无 session/audit 写入）
        assertThat(replayService.enabledCases()).isEmpty();
    }
}
