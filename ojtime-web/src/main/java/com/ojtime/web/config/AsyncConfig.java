package com.ojtime.web.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

/**
 * 异步执行开关（阶段 P3-A）。
 *
 * <p>为 AI 任务提供 {@code @Async} 能力：AI 生成慢、可能超时，绝不阻塞请求主流程
 * （方案 v2 §11.1）。执行器 {@code aiTaskExecutor} 用有界队列 + CallerRuns 拒绝策略，
 * 过载时退化为同步执行而非丢任务。</p>
 */
@Configuration
@EnableAsync
public class AsyncConfig {

    /** AI 任务线程池。 */
    @Bean(name = "aiTaskExecutor")
    public Executor aiTaskExecutor() {
        ThreadPoolTaskExecutor ex = new ThreadPoolTaskExecutor();
        ex.setCorePoolSize(2);
        ex.setMaxPoolSize(4);
        ex.setQueueCapacity(200);
        ex.setKeepAliveSeconds(60);
        ex.setThreadNamePrefix("ai-task-");
        ex.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.CallerRunsPolicy());
        ex.initialize();
        return ex;
    }
}
