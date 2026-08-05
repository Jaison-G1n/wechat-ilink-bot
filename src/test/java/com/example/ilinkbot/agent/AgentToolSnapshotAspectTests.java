package com.example.ilinkbot.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.config.AgentStepCacheProperties;
import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.db.repository.agent.AgentStepSnapshotRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

class AgentToolSnapshotAspectTests {

    @TempDir
    Path tempDir;

    private AgentStepSnapshotService snapshotService;
    private AgentToolSnapshotAspect aspect;
    private ToolCachePolicyRegistry registry;
    private FakeTool target;
    private FakeTool proxy;

    @BeforeEach
    void setUp() {
        var dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "agent-step.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        ClockProvider clock = SkillRuntimeTestSupport.clock();
        AgentStepCacheProperties properties = new AgentStepCacheProperties();
        properties.setEnabled(true);
        properties.setDefaultTtl(Duration.ofSeconds(120));
        properties.setHmacKey("test-key");
        properties.getCachePolicyOverrides().put("fake_read", "READ");
        snapshotService = new AgentStepSnapshotService(
                new AgentStepSnapshotRepository(SkillRuntimeTestSupport.jdbc(dataSource)), clock, properties);
        registry = new ToolCachePolicyRegistry(properties);
        aspect = new AgentToolSnapshotAspect(
                snapshotService, registry, new ToolFingerprintService(properties),
                new ToolArgumentCanonicalizer(), new ToolArgumentRedactor(),
                new ToolCacheInvalidationService(), properties, clock, new ObjectMapper());
        target = new FakeTool();
        AspectJProxyFactory factory = new AspectJProxyFactory(target);
        factory.addAspect(aspect);
        proxy = factory.getProxy();
    }

    @Test
    void readToolCacheHitReusesResultAndSkipsRealExecution() {
        AgentExecutionContext context = context(1L, "task-1", "attempt-1");
        AgentExecutionContextHolder.set(context);
        try {
            FakeTool.FakeResult first = proxy.read(5);
            FakeTool.FakeResult second = proxy.read(5);
            assertThat(target.calls()).isEqualTo(1);
            assertThat(first.value()).isEqualTo(5);
            assertThat(second.value()).isEqualTo(5);
            var snapshots = snapshotService.recent(1L, 10);
            assertThat(snapshots.stream().filter(s -> s.status().equals(AgentStepStatus.CACHE_HIT.name())))
                    .hasSize(1);
            assertThat(snapshots.stream().filter(s -> s.status().equals(AgentStepStatus.CACHE_HIT.name()))
                    .findFirst().get().sourceSnapshotId()).isNotNull();
        } finally {
            AgentExecutionContextHolder.clear();
        }
    }

    @Test
    void writeToolIsNeverCached() {
        AgentExecutionContextHolder.set(context(1L, "task-2", "attempt-2"));
        try {
            proxy.write(7);
            proxy.write(7);
            assertThat(target.calls()).isEqualTo(2);
            assertThat(snapshotService.recent(1L, 10).stream()
                    .anyMatch(s -> s.status().equals(AgentStepStatus.CACHE_HIT.name()))).isFalse();
        } finally {
            AgentExecutionContextHolder.clear();
        }
    }

    @Test
    void failureIsRecordedAndPropagated() {
        AgentExecutionContextHolder.set(context(1L, "task-3", "attempt-3"));
        try {
            assertThatThrownBy(() -> proxy.fail()).isInstanceOf(IllegalStateException.class);
            assertThat(snapshotService.recent(1L, 10).stream()
                    .anyMatch(s -> s.status().equals(AgentStepStatus.FAILED.name()))).isTrue();
        } finally {
            AgentExecutionContextHolder.clear();
        }
    }

    @Test
    void toolWorksWithoutExecutionContextButIsNotCached() {
        AgentExecutionContextHolder.clear();
        FakeTool.FakeResult first = proxy.read(9);
        FakeTool.FakeResult second = proxy.read(9);
        assertThat(first.value()).isEqualTo(9);
        assertThat(second.value()).isEqualTo(9);
        assertThat(target.calls()).isEqualTo(2);
    }

    private AgentExecutionContext context(Long userId, String taskId, String attemptId) {
        return new AgentExecutionContext(taskId, attemptId, null, userId, "conv-1", "trace-1",
                null, java.time.Instant.now());
    }

    public static class FakeTool {
        private int calls;

        @Tool(name = "fake_read", description = "只读测试工具")
        public FakeResult read(@ToolParam(description = "value") int value) {
            calls++;
            return new FakeResult(value, "r");
        }

        @Tool(name = "fake_write", description = "写测试工具")
        public FakeResult write(@ToolParam(description = "value") int value) {
            calls++;
            return new FakeResult(value, "w");
        }

        @Tool(name = "fake_fail", description = "失败测试工具")
        public FakeResult fail() {
            calls++;
            throw new IllegalStateException("boom");
        }

        public int calls() {
            return calls;
        }

        public record FakeResult(int value, String tag) {
        }
    }
}
