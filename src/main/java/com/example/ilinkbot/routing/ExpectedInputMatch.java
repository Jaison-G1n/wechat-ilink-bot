package com.example.ilinkbot.routing;

import java.util.List;
import java.util.Map;

public record ExpectedInputMatch(
        Map<String, Object> matched,
        List<MissingField> stillMissing,
        boolean mismatch
) {
    public ExpectedInputMatch {
        matched = matched == null ? Map.of() : Map.copyOf(matched);
        stillMissing = stillMissing == null ? List.of() : List.copyOf(stillMissing);
    }

    public static ExpectedInputMatch none() {
        return new ExpectedInputMatch(Map.of(), List.of(), true);
    }
}
