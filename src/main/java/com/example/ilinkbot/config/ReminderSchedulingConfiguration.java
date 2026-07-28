package com.example.ilinkbot.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration
@EnableScheduling
public class ReminderSchedulingConfiguration {

    @Bean(name = "reminderTaskScheduler")
    ThreadPoolTaskScheduler reminderTaskScheduler(ReminderProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(Math.max(1, properties.getSchedulerPoolSize()));
        scheduler.setThreadNamePrefix("reminder-scheduler-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds((int) Math.max(1, properties.getShutdownTimeout().toSeconds()));
        scheduler.setRemoveOnCancelPolicy(true);
        scheduler.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        scheduler.initialize();
        return scheduler;
    }
}
