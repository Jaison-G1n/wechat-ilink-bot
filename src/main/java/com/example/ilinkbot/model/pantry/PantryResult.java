package com.example.ilinkbot.model.pantry;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PantryResult(
        boolean success,
        String operation,
        String message,
        PantryItem updatedItem,
        List<PantryItem> items,
        String errorCode,
        String errorMessage
) {

    public PantryResult {
        items = items == null ? null : List.copyOf(items);
    }

    public static PantryResult list(List<PantryItem> items) {
        return new PantryResult(true, "list", "pantry items listed", null, items, null, null);
    }

    public static PantryResult success(String operation, String message, PantryItem updatedItem) {
        return new PantryResult(true, operation, message, updatedItem, null, null, null);
    }

    public static PantryResult failure(String operation, String errorCode, String errorMessage) {
        return new PantryResult(false, operation, null, null, null, errorCode, errorMessage);
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PantryItem(
            String name,
            BigDecimal quantity,
            String unit
    ) {
    }
}
