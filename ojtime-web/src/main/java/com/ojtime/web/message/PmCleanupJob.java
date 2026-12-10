package com.ojtime.web.message;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 私信回收站清理（阶段99）。
 *
 * <p>每天 03:30 物理删除「软删超过 {@value #RETENTION_DAYS} 天」的私信。
 * 调度依赖应用上的 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。</p>
 *
 * <p>清理动作由 {@link PmAdminService#purgeBefore(int)} 上的 {@code @Audit(pm.purge)} 留痕。</p>
 */
@Component
public class PmCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(PmCleanupJob.class);

    private final PmAdminService pmAdminService;

    public PmCleanupJob(PmAdminService pmAdminService) {
        this.pmAdminService = pmAdminService;
    }

    /** 每天 03:30 执行。 */
    @Scheduled(cron = "0 30 3 * * *")
    public void cleanup() {
        try {
            int n = pmAdminService.purgeBefore(PmAdminService.RETENTION_DAYS);
            if (n > 0) {
                log.info("私信回收站清理完成: 物理删除 {} 条（保留 {} 天）", n, PmAdminService.RETENTION_DAYS);
            }
        } catch (Exception e) {
            log.warn("私信回收站清理失败: {}", e.toString());
        }
    }
}
