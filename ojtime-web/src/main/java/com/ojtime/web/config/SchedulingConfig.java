package com.ojtime.web.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 定时任务开关（阶段57）。
 *
 * <p>项目此前无 {@code @Scheduled}，本类统一开启调度，供审计日志每日清理
 * （{@code AuditCleanupJob}）使用。</p>
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
