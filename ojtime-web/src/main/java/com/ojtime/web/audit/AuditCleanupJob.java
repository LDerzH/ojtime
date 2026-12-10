package com.ojtime.web.audit;

import com.ojtime.web.audit.entity.AuditLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 审计日志保留期清理（阶段57）。
 *
 * <p>每天凌晨 3:00 清理早于 {@value #RETENTION_DAYS} 天的记录（默认 90 天）。
 * 调度依赖应用上的 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。</p>
 *
 * <p>清理动作本身也记一条审计（{@code system.audit.cleanup}，actor 为空=系统）。</p>
 */
@Component
public class AuditCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AuditCleanupJob.class);

    /** 保留天数。 */
    public static final int RETENTION_DAYS = 90;

    private final AuditService auditService;

    public AuditCleanupJob(AuditService auditService) {
        this.auditService = auditService;
    }

    /** 每天 03:00 执行。 */
    @Scheduled(cron = "0 0 3 * * *")
    public void cleanup() {
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(RETENTION_DAYS);
        int deleted;
        try {
            deleted = auditService.cleanupBefore(cutoff);
        } catch (Exception e) {
            log.warn("审计日志清理失败: {}", e.toString());
            return;
        }
        try {
            AuditLog entry = new AuditLog();
            entry.setAction("system.audit.cleanup");
            entry.setTargetType("audit_log");
            entry.setSuccess(true);
            entry.setDetail("{\"deleted\":" + deleted + ",\"cutoff\":\"" + cutoff + "\"}");
            auditService.record(entry);
        } catch (Exception e) {
            log.warn("审计日志清理留痕失败: {}", e.toString());
        }
    }
}
