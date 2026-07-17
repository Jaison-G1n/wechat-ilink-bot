package com.example.ilinkbot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "ilink.auto-start=false",
        "vision.qwen.enabled=false",
        "image-generation.wanx.enabled=false"
})
class IlinkBotApplicationTests {

    @Test
    void contextLoads() {
    }
}
