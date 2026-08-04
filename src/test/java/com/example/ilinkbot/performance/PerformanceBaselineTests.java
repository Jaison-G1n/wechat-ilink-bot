package com.example.ilinkbot.performance;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.context.ClockProvider;
import com.example.ilinkbot.config.LargeLanguageModelProperties;
import com.example.ilinkbot.routing.ControlCommandMatcher;
import com.example.ilinkbot.routing.ExpectedInputMatcher;
import com.example.ilinkbot.routing.RuleBasedSkillRouter;
import com.example.ilinkbot.routing.replay.RouteReplayCase;
import com.example.ilinkbot.routing.replay.RouteReplayRepository;
import com.example.ilinkbot.routing.replay.RouteReplayResult;
import com.example.ilinkbot.routing.replay.RouteReplayService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Opt-in, report-producing baseline. It never changes production state and writes only under target/.
 */
@SpringBootTest(properties = {
        "ilink.auto-start=false",
        "reminder.enabled=false",
        "spring.datasource.url=jdbc:sqlite:file:performance-baseline?mode=memory&cache=shared"
})
@TestPropertySource(properties = "logging.level.root=WARN")
@EnabledIf("baselineRequested")
class PerformanceBaselineTests {

    private static final int WARMUPS = Integer.getInteger("performance.warmups", 5);
    private static final int SAMPLES = Integer.getInteger("performance.samples", 30);
    private static final List<Integer> CONCURRENCY_LEVELS = List.of(1, 5, 10);
    private static final String REMOTE_PROMPT = "请用中文给出一份约300个Token的回答：解释为什么固定回放集、固定模型参数和区分本地耗时与网络耗时，对AI系统性能测试很重要。不要使用表格。";

    private final ObjectMapper mapper;
    private final ChatClient plainChatClient;
    private final LargeLanguageModelProperties llmProperties;

    static boolean baselineRequested() {
        return Boolean.getBoolean("performance.local") || Boolean.getBoolean("performance.remote");
    }

    @Autowired
    PerformanceBaselineTests(
            ObjectMapper mapper,
            @Qualifier("plainChatClient") ChatClient plainChatClient,
            LargeLanguageModelProperties llmProperties
    ) {
        this.mapper = mapper;
        this.plainChatClient = plainChatClient;
        this.llmProperties = llmProperties;
    }

    @Test
    @EnabledIfSystemProperty(named = "performance.local", matches = "true")
    void writesLocalMockBaseline() throws Exception {
        List<RouteReplayCase> cases = mapper.readValue(
                getClass().getResourceAsStream("/replay-cases.json"),
                new TypeReference<>() {
                });
        RouteReplayService replay = new RouteReplayService(
                new ControlCommandMatcher(),
                new ExpectedInputMatcher(new ClockProvider()),
                new RuleBasedSkillRouter(),
                org.mockito.Mockito.mock(RouteReplayRepository.class));

        for (int i = 0; i < WARMUPS; i++) {
            cases.stream().filter(RouteReplayCase::enabled).forEach(replay::replay);
        }

        List<Map<String, Object>> runs = new ArrayList<>();
        for (int concurrency : CONCURRENCY_LEVELS) {
            runs.add(runLocal(replay, cases.stream().filter(RouteReplayCase::enabled).toList(), concurrency));
        }
        Map<String, Object> report = baseReport("MOCK_LOCAL_ROUTE_REPLAY");
        report.put("warmupsPerCase", WARMUPS);
        report.put("samplesPerCase", SAMPLES);
        report.put("caseCount", cases.stream().filter(RouteReplayCase::enabled).count());
        report.put("runs", runs);
        writeReport("baseline-mock-local.json", report);
        assertThat(runs).allSatisfy(run -> assertThat(run.get("errors")).isEqualTo(0));
    }

    @Test
    @EnabledIfSystemProperty(named = "performance.remote", matches = "true")
    void writesRemoteModelBaseline() throws Exception {
        for (int i = 0; i < WARMUPS; i++) {
            callRemote();
        }
        List<RemoteSample> samples = new ArrayList<>();
        for (int i = 0; i < SAMPLES; i++) {
            samples.add(callRemote());
        }

        Map<String, Object> report = baseReport("REAL_REMOTE_MODEL_SYNC");
        report.put("warmups", WARMUPS);
        report.put("samples", SAMPLES);
        report.put("configuredModel", llmProperties.getPlainModel());
        report.put("configuredTemperature", llmProperties.getTemperature());
        report.put("modelTtftMs", null);
        report.put("modelTtftStatus", "NOT_APPLICABLE_SYNC_CALL");
        report.put("latency", latencyStatistics(samples.stream().map(RemoteSample::elapsedNanos).toList()));
        report.put("successfulSamples", samples.stream().filter(RemoteSample::success).count());
        report.put("failedSamples", samples.stream().filter(sample -> !sample.success()).count());
        report.put("failureTypes", samples.stream().filter(sample -> !sample.success())
                .collect(java.util.stream.Collectors.groupingBy(RemoteSample::failureType,
                        java.util.stream.Collectors.counting())));
        report.put("usageCoverage", ratio(samples.stream().filter(RemoteSample::hasRealUsage).count(), samples.size()));
        report.put("promptTokens", tokenStatistics(samples, true));
        report.put("completionTokens", tokenStatistics(samples, false));
        report.put("generationTokensPerSecond", null);
        report.put("generationTokensPerSecondStatus", "NOT_APPLICABLE_SYNC_CALL");
        writeReport("baseline-remote-model.json", report);
        assertThat(samples).allMatch(RemoteSample::success);
    }

    private Map<String, Object> runLocal(RouteReplayService replay, List<RouteReplayCase> cases, int concurrency)
            throws Exception {
        var executor = Executors.newFixedThreadPool(concurrency);
        AtomicInteger errors = new AtomicInteger();
        List<Callable<Long>> tasks = new ArrayList<>();
        for (int sample = 0; sample < SAMPLES; sample++) {
            for (RouteReplayCase replayCase : cases) {
                tasks.add(() -> {
                    long started = System.nanoTime();
                    RouteReplayResult result = replay.replay(replayCase);
                    long elapsed = System.nanoTime() - started;
                    if (!result.matched()) {
                        errors.incrementAndGet();
                    }
                    return elapsed;
                });
            }
        }
        long wallStarted = System.nanoTime();
        List<Long> latencies = executor.invokeAll(tasks).stream().map(future -> {
            try {
                return future.get();
            } catch (Exception exception) {
                errors.incrementAndGet();
                return 0L;
            }
        }).toList();
        long wallNanos = System.nanoTime() - wallStarted;
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        Map<String, Object> run = new LinkedHashMap<>();
        run.put("concurrency", concurrency);
        run.put("requests", tasks.size());
        run.put("errors", errors.get());
        run.put("wallMs", millis(wallNanos));
        run.put("requestsPerSecond", decimal(tasks.size() / (wallNanos / 1_000_000_000.0)));
        run.put("latency", latencyStatistics(latencies));
        return run;
    }

    private RemoteSample callRemote() {
        long started = System.nanoTime();
        try {
            ChatResponse response = plainChatClient.prompt().user(REMOTE_PROMPT).call().chatResponse();
            long elapsed = System.nanoTime() - started;
            Usage usage = response == null || response.getMetadata() == null
                    ? null : response.getMetadata().getUsage();
            Integer prompt = usage == null ? null : usage.getPromptTokens();
            Integer completion = usage == null ? null : usage.getCompletionTokens();
            boolean contentPresent = response != null && response.getResult() != null
                    && response.getResult().getOutput() != null
                    && response.getResult().getOutput().getText() != null
                    && !response.getResult().getOutput().getText().isBlank();
            return new RemoteSample(elapsed, contentPresent, prompt, completion,
                    contentPresent ? null : "EMPTY_RESPONSE");
        } catch (RuntimeException exception) {
            return new RemoteSample(System.nanoTime() - started, false, null, null,
                    exception.getClass().getSimpleName());
        }
    }

    private Map<String, Object> tokenStatistics(List<RemoteSample> samples, boolean prompt) {
        List<Long> values = samples.stream()
                .map(sample -> prompt ? sample.promptTokens() : sample.completionTokens())
                .filter(java.util.Objects::nonNull)
                .map(Integer::longValue)
                .toList();
        return values.isEmpty() ? Map.of("status", "NOT_AVAILABLE") : tokenStatistics(values);
    }

    private Map<String, Object> latencyStatistics(List<Long> nanos) {
        List<Long> sorted = nanos.stream().sorted(Comparator.naturalOrder()).toList();
        if (sorted.isEmpty()) {
            return Map.of("count", 0);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", sorted.size());
        result.put("p50", millis(percentile(sorted, 50)));
        result.put("p95", millis(percentile(sorted, 95)));
        result.put("p99", millis(percentile(sorted, 99)));
        result.put("min", millis(sorted.getFirst()));
        result.put("max", millis(sorted.getLast()));
        result.put("unit", "ms");
        return result;
    }

    private Map<String, Object> tokenStatistics(List<Long> tokens) {
        List<Long> sorted = tokens.stream().sorted(Comparator.naturalOrder()).toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("count", sorted.size());
        result.put("p50", percentile(sorted, 50));
        result.put("p95", percentile(sorted, 95));
        result.put("p99", percentile(sorted, 99));
        result.put("min", sorted.getFirst());
        result.put("max", sorted.getLast());
        result.put("unit", "tokens");
        return result;
    }

    private long percentile(List<Long> sorted, int percentile) {
        int index = Math.max(0, (int) Math.ceil(percentile / 100.0 * sorted.size()) - 1);
        return sorted.get(index);
    }

    private Map<String, Object> baseReport(String kind) {
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("schemaVersion", 1);
        report.put("kind", kind);
        report.put("recordedAt", Instant.now().toString());
        report.put("javaVersion", System.getProperty("java.version"));
        report.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        report.put("processors", Runtime.getRuntime().availableProcessors());
        report.put("maxHeapBytes", Runtime.getRuntime().maxMemory());
        return report;
    }

    private void writeReport(String fileName, Map<String, Object> report) throws IOException {
        Path output = Path.of("target", "performance", fileName);
        Files.createDirectories(output.getParent());
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.toFile(), report);
    }

    private double millis(long nanos) {
        return decimal(Duration.ofNanos(nanos).toNanos() / 1_000_000.0);
    }

    private double ratio(long numerator, long denominator) {
        return denominator == 0 ? 0 : decimal(numerator / (double) denominator);
    }

    private double decimal(double value) {
        return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP).doubleValue();
    }

    private record RemoteSample(
            long elapsedNanos,
            boolean success,
            Integer promptTokens,
            Integer completionTokens,
            String failureType
    ) {
        boolean hasRealUsage() {
            return promptTokens != null && completionTokens != null;
        }
    }
}
