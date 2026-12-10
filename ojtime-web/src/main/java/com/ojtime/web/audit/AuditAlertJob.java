package com.ojtime.web.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 审计告警扫描（阶段100「便于网站管理」· 审计告警）。
 *
 * <p>每 10 分钟扫描一次 {@code audit_log} 近窗口的异常密集操作（规则见
 * {@link AuditAlertService}），命中即落 {@code audit_alert} 并通知站点所有者。
 * 调度依赖应用上的 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。</p>
 */
@Component
public class AuditAlertJob {

    private static final Logger log = LoggerFactory.getLogger(AuditAlertJob.class);

    private final AuditAlertService auditAlertService;

    public AuditAlertJob(AuditAlertService auditAlertService) {
        this.auditAlertService = auditAlertService;
    }

    /** 每 10 分钟执行一次（整点后第 5/15/25…分，与禁言到期任务错开）。 */
    @Scheduled(cron = "0 5/10 * * * *")
    public void scan() {
        try {
            int n = auditAlertService.scan();
            if (n > 0) {
                log.info("审计告警扫描完成：新增 {} 条", n);
            }
        } catch (Exception e) {
            log.warn("审计告警扫描失败: {}", e.toString());
        }
    }
}
