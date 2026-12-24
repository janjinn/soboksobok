package com.ssafy.sobok.config;

import org.springframework.context.annotation.*;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class SavingsReportConfig {
    @Bean(name="savingsReportExecutor")
    public ThreadPoolTaskExecutor savingsReportExecutor() {
        var executor=new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);executor.setMaxPoolSize(2);executor.setQueueCapacity(8);
        executor.setThreadNamePrefix("savings-report-");executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }
}
