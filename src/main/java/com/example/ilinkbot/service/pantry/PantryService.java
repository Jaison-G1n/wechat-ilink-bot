package com.example.ilinkbot.service.pantry;

import com.example.ilinkbot.model.pantry.PantryRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.pantry.PantryResult.PantryItem;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

@Service
public class PantryService {

    private static final Set<String> SUPPORTED_ACTIONS = Set.of("add", "set", "consume", "remove");

    private final ConcurrentHashMap<String, ConcurrentHashMap<String, PantryItem>> pantryByUser = new ConcurrentHashMap<>();

    public PantryResult list(String userId) {
        String userKey = userKey(userId);
        if (!StringUtils.hasText(userKey)) {
            return PantryResult.failure("list", "PANTRY_INTERNAL_ERROR", "current user context is required");
        }

        Map<String, PantryItem> userPantry = pantryByUser.get(userKey);
        if (userPantry == null || userPantry.isEmpty()) {
            return PantryResult.list(java.util.List.of());
        }

        return PantryResult.list(userPantry.values().stream()
                .sorted(Comparator.comparing(PantryItem::name))
                .map(PantryService::copyItem)
                .toList());
    }

    public PantryResult update(String userId, PantryRequest request) {
        String userKey = userKey(userId);
        if (!StringUtils.hasText(userKey)) {
            return PantryResult.failure(operation(request), "PANTRY_INTERNAL_ERROR", "current user context is required");
        }

        PantryResult validationFailure = validate(request);
        if (validationFailure != null) {
            return validationFailure;
        }

        ConcurrentHashMap<String, PantryItem> userPantry = pantryByUser.computeIfAbsent(
                userKey,
                ignored -> new ConcurrentHashMap<>()
        );
        AtomicReference<PantryResult> resultRef = new AtomicReference<>();
        String itemKey = request.name();

        userPantry.compute(itemKey, (ignored, existing) -> switch (request.action()) {
            case "add" -> add(request, existing, resultRef);
            case "set" -> set(request, resultRef);
            case "consume" -> consume(request, existing, resultRef);
            case "remove" -> remove(request, existing, resultRef);
            default -> existing;
        });

        PantryResult result = resultRef.get();
        if (result == null) {
            return PantryResult.failure(request.action(), "PANTRY_INTERNAL_ERROR", "pantry update did not complete");
        }
        return result;
    }

    private PantryItem add(PantryRequest request, PantryItem existing, AtomicReference<PantryResult> resultRef) {
        if (existing != null && !existing.unit().equals(request.unit())) {
            resultRef.set(PantryResult.failure(
                    "add",
                    "UNIT_MISMATCH",
                    request.name() + "当前库存单位是" + existing.unit() + "，不能直接按" + request.unit() + "增加"
            ));
            return existing;
        }

        BigDecimal quantity = existing == null
                ? request.quantity()
                : existing.quantity().add(request.quantity());
        PantryItem updated = new PantryItem(request.name(), quantity, request.unit());
        resultRef.set(PantryResult.success("add", "pantry item added", updated));
        return updated;
    }

    private PantryItem set(PantryRequest request, AtomicReference<PantryResult> resultRef) {
        PantryItem updated = new PantryItem(request.name(), request.quantity(), request.unit());
        resultRef.set(PantryResult.success("set", "pantry item set", updated));
        return updated;
    }

    private PantryItem consume(PantryRequest request, PantryItem existing, AtomicReference<PantryResult> resultRef) {
        if (existing == null) {
            resultRef.set(PantryResult.failure(
                    "consume",
                    "ITEM_NOT_FOUND",
                    request.name() + "当前没有库存记录"
            ));
            return null;
        }
        if (!existing.unit().equals(request.unit())) {
            resultRef.set(PantryResult.failure(
                    "consume",
                    "UNIT_MISMATCH",
                    request.name() + "当前库存单位是" + existing.unit() + "，不能按" + request.unit() + "消耗"
            ));
            return existing;
        }
        if (existing.quantity().compareTo(request.quantity()) < 0) {
            resultRef.set(PantryResult.failure(
                    "consume",
                    "INSUFFICIENT_STOCK",
                    request.name() + "当前库存为" + existing.quantity() + existing.unit() + "，无法消耗"
                            + request.quantity() + request.unit()
            ));
            return existing;
        }

        BigDecimal remaining = existing.quantity().subtract(request.quantity());
        if (remaining.compareTo(BigDecimal.ZERO) == 0) {
            resultRef.set(PantryResult.success(
                    "consume",
                    "pantry item consumed and removed",
                    new PantryItem(request.name(), BigDecimal.ZERO, existing.unit())
            ));
            return null;
        }

        PantryItem updated = new PantryItem(request.name(), remaining, existing.unit());
        resultRef.set(PantryResult.success("consume", "pantry item consumed", updated));
        return updated;
    }

    private PantryItem remove(PantryRequest request, PantryItem existing, AtomicReference<PantryResult> resultRef) {
        if (existing == null) {
            resultRef.set(PantryResult.success("remove", "pantry item did not exist", null));
            return null;
        }
        resultRef.set(PantryResult.success("remove", "pantry item removed", existing));
        return null;
    }

    private PantryResult validate(PantryRequest request) {
        if (request == null) {
            return PantryResult.failure("unknown", "INVALID_TOOL_ARGUMENTS", "pantry request is required");
        }

        String action = request.action();
        if (!StringUtils.hasText(action) || !SUPPORTED_ACTIONS.contains(action)) {
            return PantryResult.failure(operation(request), "INVALID_ACTION", "action must be add, set, consume, or remove");
        }
        if (!StringUtils.hasText(request.name())) {
            return PantryResult.failure(action, "INVALID_ITEM_NAME", "item name is required");
        }
        if ("remove".equals(action)) {
            return null;
        }
        if (request.quantity() == null || request.quantity().compareTo(BigDecimal.ZERO) <= 0) {
            return PantryResult.failure(action, "INVALID_QUANTITY", "quantity must be greater than 0");
        }
        if (!StringUtils.hasText(request.unit())) {
            return PantryResult.failure(action, "INVALID_UNIT", "unit is required");
        }
        return null;
    }

    private static PantryItem copyItem(PantryItem item) {
        return new PantryItem(item.name(), item.quantity(), item.unit());
    }

    private String userKey(String userId) {
        return StringUtils.hasText(userId) ? userId.trim() : "";
    }

    private String operation(PantryRequest request) {
        return request == null || !StringUtils.hasText(request.action()) ? "unknown" : request.action();
    }
}
