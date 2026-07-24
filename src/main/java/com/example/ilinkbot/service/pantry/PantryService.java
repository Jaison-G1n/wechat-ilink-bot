package com.example.ilinkbot.service.pantry;

import com.example.ilinkbot.db.model.PantryInventoryRecord;
import com.example.ilinkbot.db.repository.PantryInventoryRepository;
import com.example.ilinkbot.model.pantry.PantryRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.pantry.PantryResult.PantryItem;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@RequiredArgsConstructor
public class PantryService {

    private static final Set<String> ACTIONS = Set.of("add", "set", "consume", "remove");
    private static final Set<String> COUNT_UNITS = Set.of(
            "个", "颗", "片", "盒", "瓶", "袋", "根", "只", "枚", "份");
    private final PantryInventoryRepository repository;

    @Transactional(readOnly = true)
    public PantryResult listByDatabaseUserId(long userId) {
        return PantryResult.list(repository.findAll(userId).stream().map(this::item).toList());
    }

    @Transactional
    public PantryResult update(long userId, PantryRequest request) {
        PantryResult invalid = validate(request);
        if (invalid != null) return invalid;
        String action = request.action();
        String normalizedName = PantryRequest.normalizeName(request.name());
        if ("remove".equals(action)) {
            repository.delete(userId, normalizedName);
            return PantryResult.success(action, "pantry item removed", null);
        }

        NormalizedQuantity normalized = normalize(request.quantity(), request.unit());
        if (!normalized.success()) {
            return PantryResult.failure(action, normalized.errorCode(), normalized.errorMessage());
        }
        PantryInventoryRecord existing = repository.find(userId, normalizedName).orElse(null);
        if (existing != null && !existing.unit().equals(normalized.unit())) {
            return PantryResult.failure(action, "UNIT_MISMATCH",
                    "现有库存单位为" + existing.unit() + "，不能与" + normalized.unit() + "互换");
        }
        return switch (action) {
            case "add" -> add(userId, request.name(), normalizedName, normalized, existing);
            case "set" -> set(userId, request.name(), normalizedName, normalized, existing);
            case "consume" -> consume(userId, normalizedName, normalized, existing);
            default -> PantryResult.failure(action, "INVALID_ACTION", "unsupported pantry action");
        };
    }

    private PantryResult add(long userId, String originalName, String normalizedName,
            NormalizedQuantity quantity, PantryInventoryRecord existing) {
        try {
            PantryInventoryRecord updated = existing == null
                    ? repository.insert(userId, originalName.trim(), normalizedName, quantity.quantity(), quantity.unit())
                    : repository.add(userId, originalName.trim(), normalizedName, quantity.quantity(), quantity.unit());
            return PantryResult.success("add", "pantry item added", item(updated));
        } catch (DuplicateKeyException concurrentInsert) {
            PantryInventoryRecord current = repository.find(userId, normalizedName).orElse(null);
            if (current == null || !current.unit().equals(quantity.unit())) {
                return PantryResult.failure("add", "UNIT_MISMATCH", "concurrent pantry unit conflict");
            }
            return PantryResult.success("add", "pantry item added",
                    item(repository.add(userId, originalName.trim(), normalizedName, quantity.quantity(), quantity.unit())));
        }
    }

    private PantryResult set(long userId, String originalName, String normalizedName,
            NormalizedQuantity quantity, PantryInventoryRecord existing) {
        PantryInventoryRecord updated = existing == null
                ? repository.insert(userId, originalName.trim(), normalizedName, quantity.quantity(), quantity.unit())
                : repository.set(userId, originalName.trim(), normalizedName, quantity.quantity(), quantity.unit());
        return PantryResult.success("set", "pantry item set", item(updated));
    }

    private PantryResult consume(long userId, String normalizedName, NormalizedQuantity quantity,
            PantryInventoryRecord existing) {
        if (existing == null) return PantryResult.failure("consume", "ITEM_NOT_FOUND", "pantry item not found");
        var updated = repository.consume(userId, normalizedName, quantity.quantity(), quantity.unit());
        if (updated.isEmpty()) {
            PantryInventoryRecord current = repository.find(userId, normalizedName).orElse(null);
            if (current == null) return PantryResult.failure("consume", "ITEM_NOT_FOUND", "pantry item not found");
            if (!current.unit().equals(quantity.unit())) {
                return PantryResult.failure("consume", "UNIT_MISMATCH", "pantry unit mismatch");
            }
            return PantryResult.failure("consume", "INSUFFICIENT_STOCK", "pantry quantity is insufficient");
        }
        PantryItem result = item(updated.get());
        repository.deleteIfEmpty(userId, normalizedName);
        return PantryResult.success("consume", "pantry item consumed", result);
    }

    private PantryResult validate(PantryRequest request) {
        if (request == null) return PantryResult.failure("unknown", "INVALID_TOOL_ARGUMENTS", "request is required");
        if (!StringUtils.hasText(request.action()) || !ACTIONS.contains(request.action())) {
            return PantryResult.failure(request.action(), "INVALID_ACTION", "action must be add, set, consume, or remove");
        }
        if (!StringUtils.hasText(request.name())) {
            return PantryResult.failure(request.action(), "INVALID_ITEM_NAME", "item name is required");
        }
        if (!"remove".equals(request.action())
                && (request.quantity() == null || request.quantity().compareTo(BigDecimal.ZERO) <= 0)) {
            return PantryResult.failure(request.action(), "INVALID_QUANTITY", "quantity must be greater than 0");
        }
        if (!"remove".equals(request.action()) && !StringUtils.hasText(request.unit())) {
            return PantryResult.failure(request.action(), "INVALID_UNIT", "unit is required");
        }
        return null;
    }

    private NormalizedQuantity normalize(BigDecimal quantity, String rawUnit) {
        String unit = rawUnit.trim().toLowerCase(Locale.ROOT);
        if (Set.of("g", "克").contains(unit)) return NormalizedQuantity.ok(quantity, "g");
        if (Set.of("kg", "千克", "公斤").contains(unit)) return NormalizedQuantity.ok(quantity.multiply(BigDecimal.valueOf(1000)), "g");
        if (Set.of("ml", "毫升").contains(unit)) return NormalizedQuantity.ok(quantity, "ml");
        if (Set.of("l", "升").contains(unit)) return NormalizedQuantity.ok(quantity.multiply(BigDecimal.valueOf(1000)), "ml");
        if (COUNT_UNITS.contains(unit)) return NormalizedQuantity.ok(quantity, unit);
        return NormalizedQuantity.error("INSUFFICIENT_DATA", "unsupported unit: " + rawUnit);
    }

    private PantryItem item(PantryInventoryRecord record) {
        return new PantryItem(record.originalName(), record.quantity(), record.unit());
    }

    private record NormalizedQuantity(boolean success, BigDecimal quantity, String unit,
            String errorCode, String errorMessage) {
        static NormalizedQuantity ok(BigDecimal quantity, String unit) {
            return new NormalizedQuantity(true, quantity.stripTrailingZeros(), unit, null, null);
        }
        static NormalizedQuantity error(String code, String message) {
            return new NormalizedQuantity(false, null, null, code, message);
        }
    }
}
