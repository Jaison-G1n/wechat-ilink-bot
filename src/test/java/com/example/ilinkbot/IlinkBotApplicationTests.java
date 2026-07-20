package com.example.ilinkbot;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class IlinkBotApplicationTests {

    @Test
    void applicationClassLoads() {
        assertDoesNotThrow(() -> Class.forName(IlinkBotApplication.class.getName()));
    }

    @Test
    void applicationIsARealSpringBootEntryPoint() {
        assertNotNull(IlinkBotApplication.class.getAnnotation(SpringBootApplication.class));
    }
}


