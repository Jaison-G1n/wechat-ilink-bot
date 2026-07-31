package com.example.ilinkbot.config;

import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
public class AgentLoopConfiguration {

    @Bean(name = "agentLoopExecutor", destroyMethod = "shutdownGracefully")
    public ThreadPoolExecutor agentLoopExecutor(AgentLoopProperties properties) {
        int corePoolSize = Math.max(1, properties.getCorePoolSize());
        int maxPoolSize = Math.max(corePoolSize, properties.getMaxPoolSize());
        int queueCapacity = Math.max(1, properties.getQueueCapacity());
        ThreadFactory factory = Thread.ofPlatform().name("agent-loop-", 0).factory();
        return new AgentLoopThreadPoolExecutor(
                corePoolSize,
                maxPoolSize,
                Math.max(0, properties.getKeepAlive().toMillis()),
                TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(queueCapacity),
                factory,
                new LoggingAbortPolicy(),
                properties.getShutdownTimeout());
    }

    @Slf4j
    private static final class LoggingAbortPolicy extends ThreadPoolExecutor.AbortPolicy {

        @Override
        public void rejectedExecution(Runnable task, ThreadPoolExecutor executor) {
            log.warn("Agent loop task rejected activeCount={} poolSize={} corePoolSize={} queueSize={} queueCapacity={}",
                    executor.getActiveCount(), executor.getPoolSize(), executor.getCorePoolSize(),
                    executor.getQueue().size(),
                    executor.getQueue().size() + executor.getQueue().remainingCapacity());
            super.rejectedExecution(task, executor);
        }
    }

    private static final class AgentLoopThreadPoolExecutor extends ThreadPoolExecutor {

        private final Duration shutdownTimeout;

        private AgentLoopThreadPoolExecutor(
                int corePoolSize,
                int maximumPoolSize,
                long keepAliveMillis,
                TimeUnit unit,
                BlockingQueue<Runnable> workQueue,
                ThreadFactory threadFactory,
                RejectedExecutionHandler handler,
                Duration shutdownTimeout
        ) {
            super(corePoolSize, maximumPoolSize, keepAliveMillis, unit, workQueue, threadFactory, handler);
            this.shutdownTimeout = shutdownTimeout;
            prestartAllCoreThreads();
        }

        public void shutdownGracefully() {
            shutdown();
            try {
                if (!awaitTermination(shutdownTimeout.toMillis(), TimeUnit.MILLISECONDS)) {
                    log.warn("Agent loop executor did not terminate within {}ms; interrupting remaining tasks",
                            shutdownTimeout.toMillis());
                    shutdownNow();
                    awaitTermination(1, TimeUnit.SECONDS);
                }
            } catch (InterruptedException exception) {
                shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }
}
