package com.example.ilinkbot.model.pantry;

import java.math.BigDecimal;
import java.util.Locale;

public record PantryRequest(
        String action,
        String name,
        BigDecimal quantity,
        String unit
) {

    public PantryRequest {
        action = normalizeAction(action);
        name = name == null ? null : collapseWhitespace(name);
        unit = normalizeUnit(unit);
    }

    public static String normalizeName(String value) {
        if (value == null) {
            return null;
        }
        return collapseWhitespace(value).toLowerCase(Locale.ROOT);
    }

    public static String normalizeUnit(String value) {
        if (value == null) {
            return null;
        }
        return collapseWhitespace(value);
    }

    private static String normalizeAction(String value) {
        if (value == null) {
            return null;
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private static String collapseWhitespace(String value) {
        return value.trim().replaceAll("\\s+", " ");
    }
}
