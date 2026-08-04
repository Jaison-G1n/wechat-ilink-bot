package com.example.ilinkbot.routing.replay;

import com.example.ilinkbot.routing.ControlCommand;
import com.example.ilinkbot.routing.ControlCommandMatcher;
import com.example.ilinkbot.routing.ControlCommandType;
import com.example.ilinkbot.routing.ExpectedInputMatch;
import com.example.ilinkbot.routing.ExpectedInputMatcher;
import com.example.ilinkbot.routing.RouteDecision;
import com.example.ilinkbot.routing.RouteType;
import com.example.ilinkbot.routing.RuleBasedSkillRouter;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** dry-run 回放：只运行本地路由（控制指令→字段→规则），不执行业务写入、不消费确认。 */
@Service
@RequiredArgsConstructor
public class RouteReplayService {

    private final ControlCommandMatcher controlCommandMatcher;
    private final ExpectedInputMatcher expectedInputMatcher;
    private final RuleBasedSkillRouter ruleBasedSkillRouter;
    private final RouteReplayRepository repository;

    public RouteReplayResult replay(RouteReplayCase replayCase) {
        RouteReplayExpectation expectation = RouteReplayExpectation.from(replayCase);
        String text = replayCase.normalizedText();
        String relation = "";
        String skillCode = null;
        String actionCode = null;
        String fallback = null;

        ControlCommand command = controlCommandMatcher.match(text);
        if (command.type() != ControlCommandType.NONE) {
            relation = "CONTROL";
        } else {
            ExpectedInputMatch field = expectedInputMatcher.match(text, replayCase.expectedInputSchema());
            if (!field.mismatch() && !field.matched().isEmpty()) {
                relation = "FIELD_ANSWER";
            } else {
                RouteDecision decision = ruleBasedSkillRouter.classify(text);
                switch (decision.routeType()) {
                    case SKILL -> {
                        relation = decision.relation().name();
                        skillCode = decision.skillCode();
                        actionCode = decision.actionCode();
                    }
                    case LEGACY_DELEGATE -> {
                        relation = decision.relation().name();
                        fallback = "LEGACY";
                    }
                    case NONE -> {
                        relation = "FALLBACK";
                        fallback = "PLAIN_CHAT";
                    }
                }
            }
        }

        List<String> mismatches = new ArrayList<>();
        if (expectation.expectedRelation() != null && !expectation.expectedRelation().equals(relation)) {
            mismatches.add("relation expected=" + expectation.expectedRelation() + " actual=" + relation);
        }
        if (expectation.expectedSkillCode() != null
                && !expectation.expectedSkillCode().equals(skillCode)) {
            mismatches.add("skillCode expected=" + expectation.expectedSkillCode() + " actual=" + skillCode);
        }
        if (expectation.expectedActionCode() != null
                && !expectation.expectedActionCode().equals(actionCode)) {
            mismatches.add("actionCode expected=" + expectation.expectedActionCode() + " actual=" + actionCode);
        }
        if (expectation.expectedFallback() != null && !expectation.expectedFallback().equals(fallback)) {
            mismatches.add("fallback expected=" + expectation.expectedFallback() + " actual=" + fallback);
        }
        return new RouteReplayResult(replayCase.caseId(), mismatches.isEmpty(), relation,
                skillCode, actionCode, fallback, mismatches);
    }

    public RouteReplayResult replayById(String caseId) {
        return replay(repository.findById(caseId).orElseThrow(
                () -> new IllegalArgumentException("unknown replay case: " + caseId)));
    }

    public List<RouteReplayCase> enabledCases() {
        return repository.findEnabled();
    }

    public void save(RouteReplayCase replayCase) {
        repository.insert(replayCase);
    }
}
