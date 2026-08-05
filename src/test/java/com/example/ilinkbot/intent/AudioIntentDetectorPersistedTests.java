package com.example.ilinkbot.intent;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ilinkbot.config.AudioProperties;
import com.example.ilinkbot.context.EphemeralContextStore;
import com.example.ilinkbot.db.repository.EphemeralContextRepository;
import com.example.ilinkbot.skill.SkillRuntimeTestSupport;
import java.nio.file.Path;
import java.time.Duration;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AudioIntentDetectorPersistedTests {

    @TempDir
    Path tempDir;

    private EphemeralContextStore store;
    private AudioProperties properties;

    @BeforeEach
    void setUp() {
        DataSource dataSource = SkillRuntimeTestSupport.dataSource(tempDir, "audio.sqlite");
        SkillRuntimeTestSupport.migrate(dataSource);
        store = new EphemeralContextStore(
                new EphemeralContextRepository(SkillRuntimeTestSupport.jdbc(dataSource)),
                SkillRuntimeTestSupport.mapper());
        properties = new AudioProperties();
        properties.setPendingContextTtl(Duration.ofMinutes(5));
    }

    @Test
    void pendingInstructionSurvivesAcrossDetectorInstancesAndConsumesOnce() {
        AudioIntentDetector first = new AudioIntentDetector(properties, store);
        AudioIntentDetector second = new AudioIntentDetector(properties, store);

        assertThat(first.registerPending("u1", "帮我分析这段语音")).isTrue();
        assertThat(second.shouldAnalyzeRawAudio("u1", "无关转写")).isTrue();
        assertThat(second.consumePendingInstruction("u1")).contains("帮我分析这段语音");
        assertThat(first.shouldAnalyzeRawAudio("u1", "无关转写")).isFalse();
    }
}
