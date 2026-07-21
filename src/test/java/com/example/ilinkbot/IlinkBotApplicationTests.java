package com.example.ilinkbot;

import com.example.ilinkbot.db.SqliteIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "ilink.auto-start=false",
        "vision.model.enabled=false",
        "audio.model.enabled=false",
        "image-generation.model.enabled=false"
})
class IlinkBotApplicationTests extends SqliteIntegrationTestBase {

    @Test
    void contextLoads() {
    }
}
