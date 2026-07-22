package com.example.ilinkbot.service.pantry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.ilinkbot.model.pantry.PantryRequest;
import com.example.ilinkbot.model.pantry.PantryResult;
import com.example.ilinkbot.model.pantry.PantryResult.PantryItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class PantryServiceTests {

    private final PantryService service = new PantryService();

    @Test
    void newUserListReturnsSuccessfulEmptyImmutableSnapshot() {
        PantryResult result = service.list("user-1");

        assertThat(result.success()).isTrue();
        assertThat(result.operation()).isEqualTo("list");
        assertThat(result.items()).isEmpty();
        assertThatThrownBy(() -> result.items().add(item("鸡蛋", "1", "个")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void listResultsAreSortedAndUsersAreIsolated() {
        service.update("user-1", request("set", "banana", "2", "根"));
        service.update("user-1", request("set", "apple", "1", "个"));
        service.update("user-2", request("set", "apple", "9", "个"));

        PantryResult userOne = service.list("user-1");
        PantryResult userTwo = service.list("user-2");

        assertThat(userOne.items()).extracting(PantryItem::name).containsExactly("apple", "banana");
        assertThat(userOne.items().getFirst().quantity()).isEqualByComparingTo("1");
        assertThat(userTwo.items()).singleElement()
                .satisfies(item -> assertThat(item.quantity()).isEqualByComparingTo("9"));
    }

    @Test
    void addCreatesAndAccumulatesWithSameUnit() {
        PantryResult created = service.update("user-1", request("add", "鸡蛋", "6", "个"));
        PantryResult added = service.update("user-1", request("add", "鸡蛋", "2", "个"));

        assertThat(created.success()).isTrue();
        assertThat(added.success()).isTrue();
        assertThat(added.updatedItem().quantity()).isEqualByComparingTo("8");
        assertThat(service.list("user-1").items()).singleElement()
                .satisfies(item -> assertThat(item.quantity()).isEqualByComparingTo("8"));
    }

    @Test
    void addRejectsUnitMismatchAndInvalidInputs() {
        service.update("user-1", request("add", "牛奶", "1", "瓶"));

        PantryResult mismatch = service.update("user-1", request("add", "牛奶", "500", "毫升"));
        PantryResult zero = service.update("user-1", request("add", "鸡蛋", "0", "个"));
        PantryResult negative = service.update("user-1", request("add", "鸡蛋", "-1", "个"));
        PantryResult blankUnit = service.update("user-1", request("add", "鸡蛋", "1", " "));

        assertThat(mismatch.success()).isFalse();
        assertThat(mismatch.errorCode()).isEqualTo("UNIT_MISMATCH");
        assertThat(mismatch.errorMessage()).contains("瓶");
        assertThat(zero.errorCode()).isEqualTo("INVALID_QUANTITY");
        assertThat(negative.errorCode()).isEqualTo("INVALID_QUANTITY");
        assertThat(blankUnit.errorCode()).isEqualTo("INVALID_UNIT");
        assertThat(service.list("user-1").items()).singleElement()
                .satisfies(item -> assertThat(item.quantity()).isEqualByComparingTo("1"));
    }

    @Test
    void setCreatesAndOverwritesQuantityAndUnit() {
        PantryResult created = service.update("user-1", request("set", "番茄", "3", "个"));
        PantryResult overwritten = service.update("user-1", request("set", "番茄", "500", "克"));

        assertThat(created.success()).isTrue();
        assertThat(overwritten.success()).isTrue();
        assertThat(overwritten.updatedItem().quantity()).isEqualByComparingTo("500");
        assertThat(overwritten.updatedItem().unit()).isEqualTo("克");
        assertThat(service.list("user-1").items()).singleElement()
                .satisfies(item -> {
                    assertThat(item.name()).isEqualTo("番茄");
                    assertThat(item.quantity()).isEqualByComparingTo("500");
                    assertThat(item.unit()).isEqualTo("克");
                });
    }

    @Test
    void setRejectsInvalidQuantityAndMissingUnit() {
        PantryResult invalidQuantity = service.update("user-1", request("set", "番茄", null, "个"));
        PantryResult missingUnit = service.update("user-1", request("set", "番茄", "1", null));

        assertThat(invalidQuantity.success()).isFalse();
        assertThat(invalidQuantity.errorCode()).isEqualTo("INVALID_QUANTITY");
        assertThat(missingUnit.success()).isFalse();
        assertThat(missingUnit.errorCode()).isEqualTo("INVALID_UNIT");
        assertThat(service.list("user-1").items()).isEmpty();
    }

    @Test
    void consumeUpdatesRejectsFailuresDeletesAtZeroAndNeverGoesNegative() {
        service.update("user-1", request("set", "鸡蛋", "3", "个"));

        PantryResult consumed = service.update("user-1", request("consume", "鸡蛋", "1", "个"));
        PantryResult insufficient = service.update("user-1", request("consume", "鸡蛋", "3", "个"));
        PantryResult mismatch = service.update("user-1", request("consume", "鸡蛋", "1", "克"));
        PantryResult notFound = service.update("user-1", request("consume", "牛奶", "1", "瓶"));
        PantryResult consumedToZero = service.update("user-1", request("consume", "鸡蛋", "2", "个"));

        assertThat(consumed.success()).isTrue();
        assertThat(consumed.updatedItem().quantity()).isEqualByComparingTo("2");
        assertThat(insufficient.success()).isFalse();
        assertThat(insufficient.errorCode()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(mismatch.errorCode()).isEqualTo("UNIT_MISMATCH");
        assertThat(notFound.errorCode()).isEqualTo("ITEM_NOT_FOUND");
        assertThat(consumedToZero.success()).isTrue();
        assertThat(consumedToZero.updatedItem().quantity()).isEqualByComparingTo("0");
        assertThat(service.list("user-1").items()).isEmpty();
    }

    @Test
    void removeDeletesExistingItemAndIsIdempotentWithoutQuantity() {
        service.update("user-1", request("set", "牛奶", "1", "瓶"));

        PantryResult removed = service.update("user-1", new PantryRequest("remove", "牛奶", null, null));
        PantryResult removedAgain = service.update("user-1", new PantryRequest("remove", "牛奶", null, null));

        assertThat(removed.success()).isTrue();
        assertThat(removed.updatedItem().name()).isEqualTo("牛奶");
        assertThat(removedAgain.success()).isTrue();
        assertThat(removedAgain.updatedItem()).isNull();
        assertThat(service.list("user-1").items()).isEmpty();
    }

    @Test
    void normalizesActionNameWhitespaceUnitAndEnglishCase() {
        PantryResult first = service.update("user-1", new PantryRequest(" ADD ", "  Canned   Beans  ", bd("2"), " can "));
        PantryResult second = service.update("user-1", new PantryRequest("add", "canned beans", bd("3"), "can"));

        assertThat(first.success()).isTrue();
        assertThat(first.updatedItem().name()).isEqualTo("canned beans");
        assertThat(first.updatedItem().unit()).isEqualTo("can");
        assertThat(second.updatedItem().quantity()).isEqualByComparingTo("5");
        assertThat(service.list("user-1").items()).singleElement()
                .satisfies(item -> assertThat(item.name()).isEqualTo("canned beans"));
    }

    @Test
    void invalidActionBlankNameAndMissingUserContextReturnStructuredFailures() {
        PantryResult invalidAction = service.update("user-1", request("eat", "鸡蛋", "1", "个"));
        PantryResult blankName = service.update("user-1", request("add", "  ", "1", "个"));
        PantryResult missingUserOnList = service.list(" ");
        PantryResult missingUserOnUpdate = service.update(null, request("add", "鸡蛋", "1", "个"));

        assertThat(invalidAction.errorCode()).isEqualTo("INVALID_ACTION");
        assertThat(blankName.errorCode()).isEqualTo("INVALID_ITEM_NAME");
        assertThat(missingUserOnList.errorCode()).isEqualTo("PANTRY_INTERNAL_ERROR");
        assertThat(missingUserOnUpdate.errorCode()).isEqualTo("PANTRY_INTERNAL_ERROR");
    }

    @Test
    void concurrentAddDoesNotLoseUpdates() throws Exception {
        runConcurrently(100, () -> {
            PantryResult result = service.update("user-1", request("add", "鸡蛋", "1", "个"));
            assertThat(result.success()).isTrue();
        });

        assertThat(service.list("user-1").items()).singleElement()
                .satisfies(item -> assertThat(item.quantity()).isEqualByComparingTo("100"));
    }

    @Test
    void concurrentConsumeDoesNotCreateNegativeStock() throws Exception {
        service.update("user-1", request("set", "鸡蛋", "50", "个"));
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger insufficient = new AtomicInteger();

        runConcurrently(100, () -> {
            PantryResult result = service.update("user-1", request("consume", "鸡蛋", "1", "个"));
            if (result.success()) {
                successes.incrementAndGet();
            } else if ("INSUFFICIENT_STOCK".equals(result.errorCode()) || "ITEM_NOT_FOUND".equals(result.errorCode())) {
                insufficient.incrementAndGet();
            }
        });

        assertThat(successes.get()).isEqualTo(50);
        assertThat(insufficient.get()).isEqualTo(50);
        assertThat(service.list("user-1").items()).isEmpty();
    }

    @Test
    void twoConcurrentConsumesOfLastItemAllowAtMostOneSuccess() throws Exception {
        service.update("user-1", request("set", "鸡蛋", "1", "个"));
        AtomicInteger successes = new AtomicInteger();

        runConcurrently(2, () -> {
            PantryResult result = service.update("user-1", request("consume", "鸡蛋", "1", "个"));
            if (result.success()) {
                successes.incrementAndGet();
            }
        });

        assertThat(successes.get()).isEqualTo(1);
        assertThat(service.list("user-1").items()).isEmpty();
    }

    private PantryRequest request(String action, String name, String quantity, String unit) {
        return new PantryRequest(action, name, bd(quantity), unit);
    }

    private BigDecimal bd(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private PantryItem item(String name, String quantity, String unit) {
        return new PantryItem(name, bd(quantity), unit);
    }

    private void runConcurrently(int tasks, ThrowingRunnable action) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(tasks);
        CountDownLatch ready = new CountDownLatch(tasks);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(tasks);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        for (int i = 0; i < tasks; i++) {
            executor.submit(() -> {
                ready.countDown();
                try {
                    start.await();
                    action.run();
                } catch (Throwable throwable) {
                    failure.compareAndSet(null, throwable);
                } finally {
                    done.countDown();
                }
            });
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        executor.shutdownNow();
        if (failure.get() != null) {
            throw new AssertionError("concurrent task failed", failure.get());
        }
    }

    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
