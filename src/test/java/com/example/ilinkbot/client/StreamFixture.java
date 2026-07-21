package com.example.ilinkbot.client;

import java.util.Arrays;
import java.util.stream.Stream;

final class StreamFixture {

    private StreamFixture() {
    }

    static Stream<String> lines(String text) {
        return Arrays.stream(text.split("\\R"));
    }
}
