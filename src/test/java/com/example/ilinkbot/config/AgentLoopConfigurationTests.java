package com.example.ilinkbot.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class AgentLoopConfigurationTests {

    private final AgentLoopConfiguration configuration = new AgentLoopConfiguration();

    @Test
    void createsBoundedExecutorWithExplicitThreadsAndObservableState() throws Exception {
        AgentLoopProperties properties = new AgentLoopProperties();
        properties.setCorePoolSize(2);
        properties.setMaxPoolSize(2);
        properties.setQueueCapacity(3);

        ThreadPoolExecutor executor = configuration.agentLoopExecutor(properties);
        try {
            assertThat(executor.getCorePoolSize()).isEqualTo(2);
            assertThat(executor.getMaximumPoolSize()).isEqualTo(2);
            assertThat(executor.getQueue().remainingCapacity()).isEqualTo(3);
            assertThat(executor.getPoolSize()).isEqualTo(2);

            CountDownLatch started = new CountDownLatch(2);
            CountDownLatch release = new CountDownLatch(1);
            for (int i = 0; i < 2; i++) {
                executor.submit(() -> {
                    started.countDown();
                    await(release);
                });
            }
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(executor.getActiveCount()).isEqualTo(2);
            assertThat(executor.getQueue().size()).isZero();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void usesAgentLoopThreadNamePrefix() throws Exception {
        AgentLoopProperties properties = new AgentLoopProperties();
        properties.setCorePoolSize(1);
        properties.setMaxPoolSize(1);
        properties.setQueueCapacity(1);

        ThreadPoolExecutor executor = configuration.agentLoopExecutor(properties);
        try {
            Future<String> threadName = executor.submit(() -> Thread.currentThread().getName());
            assertThat(threadName.get(5, TimeUnit.SECONDS)).startsWith("agent-loop-");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsTaskWhenQueueIsFull() throws Exception {
        AgentLoopProperties properties = new AgentLoopProperties();
        properties.setCorePoolSize(1);
        properties.setMaxPoolSize(1);
        properties.setQueueCapacity(1);

        ThreadPoolExecutor executor = configuration.agentLoopExecutor(properties);
        try {
            CountDownLatch started = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            executor.submit(() -> {
                started.countDown();
                await(release);
            });
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

            executor.submit(() -> { });
            assertThat(executor.getQueue().size()).isEqualTo(1);

            assertThatThrownBy(() -> executor.submit(() -> { }))
                    .isInstanceOf(RejectedExecutionException.class);
            assertThat(executor.getQueue().size()).isEqualTo(1);
            assertThat(executor.getActiveCount()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void defaultExecutorIsBoundedAndObservable() {
        AgentLoopProperties properties = new AgentLoopProperties();
        ThreadPoolExecutor executor = configuration.agentLoopExecutor(properties);
        try {
            assertThat(executor.getCorePoolSize()).isEqualTo(4);
            assertThat(executor.getMaximumPoolSize()).isEqualTo(4);
            assertThat(executor.getQueue().remainingCapacity()).isEqualTo(32);
            assertThat(executor.getPoolSize()).isEqualTo(4);
        } finally {
            executor.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
