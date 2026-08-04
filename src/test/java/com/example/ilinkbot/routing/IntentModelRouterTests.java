package com.example.ilinkbot.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.ilinkbot.config.SkillRuntimeProperties;
import com.example.ilinkbot.context.RequestContext;
import com.example.ilinkbot.skill.api.BusinessSkill;
import com.example.ilinkbot.skill.api.RiskLevel;
import com.example.ilinkbot.skill.api.SkillInputSchemaProvider;
import com.example.ilinkbot.skill.api.SkillMetadata;
import com.example.ilinkbot.skill.api.SkillParameterCodec;
import com.example.ilinkbot.skill.runtime.SkillRegistry;
import com.example.ilinkbot.skill.api.SkillResult;
import com.example.ilinkbot.skill.runtime.session.SkillSession;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class IntentModelRouterTests {

    private final IntentModelClient modelClient = mock(IntentModelClient.class);
    private final SkillRuntimeProperties properties = new SkillRuntimeProperties();
    private IntentModelRouter router;

    @BeforeEach
    void setUp() {
        properties.setIntentModelEnabled(true);
        SkillRegistry registry = new SkillRegistry(List.of(new FakeHealthSkill()));
        router = new IntentModelRouter(registry, modelClient, properties);
    }

    @Test
    void validModelResultIsValidatedAndRiskComesFromServerMetadata() {
        when(modelClient.classify("帮我修改体重", List.of("HEALTH_GOAL_PLANNING")))
                .thenReturn(new IntentRouteResult("NEW_TOPIC", "HEALTH_GOAL_PLANNING", "UPDATE_PROFILE",
                        Map.of("weightKg", 70.0), List.of(), 0.9, "ok"));
        RouteDecision decision = router.route("帮我修改体重", List.of("HEALTH_GOAL_PLANNING"));
        assertThat(decision.routeType()).isEqualTo(RouteType.SKILL);
        assertThat(decision.skillCode()).isEqualTo("HEALTH_GOAL_PLANNING");
        assertThat(decision.actionCode()).isEqualTo("UPDATE_PROFILE");
        assertThat(decision.riskLevel()).isEqualTo(RiskLevel.WRITE);
        assertThat(decision.extractedParameters().get("weightKg")).isEqualTo(70.0);
    }

    @Test
    void illegalSkillCodeFallsBackWithoutExecuting() {
        when(modelClient.classify("xxx", List.of("HEALTH_GOAL_PLANNING")))
                .thenReturn(new IntentRouteResult("NEW_TOPIC", "NOT_REGISTERED", "VIEW_PROFILE",
                        Map.of(), List.of(), 0.9, "bad skill"));
        assertThat(router.route("xxx", List.of("HEALTH_GOAL_PLANNING")).routeType()).isEqualTo(RouteType.NONE);
    }

    @Test
    void illegalActionCodeFallsBackWithoutExecuting() {
        when(modelClient.classify("xxx", List.of("HEALTH_GOAL_PLANNING")))
                .thenReturn(new IntentRouteResult("NEW_TOPIC", "HEALTH_GOAL_PLANNING", "DELETE_EVERYTHING",
                        Map.of(), List.of(), 0.9, "bad action"));
        assertThat(router.route("xxx", List.of("HEALTH_GOAL_PLANNING")).routeType()).isEqualTo(RouteType.NONE);
    }

    @Test
    void unconvertibleParametersFallBackWithoutExecuting() {
        when(modelClient.classify("xxx", List.of("HEALTH_GOAL_PLANNING")))
                .thenReturn(new IntentRouteResult("NEW_TOPIC", "HEALTH_GOAL_PLANNING", "UPDATE_PROFILE",
                        Map.of("bad", true), List.of(), 0.9, "bad params"));
        assertThat(router.route("xxx", List.of("HEALTH_GOAL_PLANNING")).routeType()).isEqualTo(RouteType.NONE);
    }

    private static final class FakeHealthSkill implements
            BusinessSkill<Object, Object>, SkillParameterCodec<Object>, SkillInputSchemaProvider {

        @Override
        public String code() {
            return "HEALTH_GOAL_PLANNING";
        }

        @Override
        public int version() {
            return 1;
        }

        @Override
        public SkillMetadata metadata() {
            return new SkillMetadata("HEALTH_GOAL_PLANNING", "fake", "fake",
                    Map.of("VIEW_PROFILE", RiskLevel.READ, "UPDATE_PROFILE", RiskLevel.WRITE));
        }

        @Override
        public SkillResult<Object> handle(RequestContext context, SkillSession session, Object parameters) {
            return null;
        }

        @Override
        public Object fromParameters(Map<String, Object> parameters) {
            if (parameters != null && parameters.containsKey("bad")) {
                throw new IllegalArgumentException("bad parameter");
            }
            return parameters == null ? Map.of() : parameters;
        }

        @Override
        public List<ExpectedInputSchema> expectedInputs(String actionCode) {
            return List.of();
        }
    }
}
