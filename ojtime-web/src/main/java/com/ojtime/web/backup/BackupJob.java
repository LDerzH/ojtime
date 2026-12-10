package com.ojtime.web.backup;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 数据库自动备份 + 轮转（阶段100「便于网站管理」）。
 *
 * <p>每天 03:15 执行一次自动备份，并只保留最近 {@value BackupService#DEFAULT_KEEP} 份，
 * 更早的自动删除（轮转）。调度依赖应用上的 {@code @EnableScheduling}
 * （见 {@code config.SchedulingConfig}），时间点与既有任务错开：
 * 03:00 审计清理、03:30 私信回收站清理。</p>
 *
 * <p>备份 / 轮转动作本身由 {@link BackupService} 上的 {@code @Audit} 留痕（actor 为空 = 系统）。</p>
 */
@Component
public class BackupJob {

    private static final Logger log = LoggerFactory.getLogger(BackupJob.class);

    private final BackupService backupService;

    public BackupJob(BackupService backupService) {
        this.backupService = backupService;
    }

    /** 每天 03:15 执行。 */
    @Scheduled(cron = "0 15 3 * * *")
    public void autoBackup() {
        try {
            var result = backupService.backup();
            log.info("每日自动备份完成: {} ({})", result.getName(), result.getSizeText());
        } catch (Exception e) {
            log.warn("每日自动备份失败: {}", e.toString());
            return;
        }
        try {
            int deleted = backupService.pruneOld(BackupService.DEFAULT_KEEP);
            if (deleted > 0) {
                log.info("备份轮转完成: 保留 {} 份，删除 {} 份", BackupService.DEFAULT_KEEP, deleted);
            }
        } catch (Exception e) {
            log.warn("备份轮转失败: {}", e.toString());
        }
    }
}
