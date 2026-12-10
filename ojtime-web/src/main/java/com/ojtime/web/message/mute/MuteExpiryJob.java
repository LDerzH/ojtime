package com.ojtime.web.message.mute;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 禁言到期自动解除（阶段99）。
 *
 * <p>每 10 分钟扫描一次：把「到点但仍 active」的禁言记录置为失效（active=false）。
 * 调度依赖应用上的 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。</p>
 *
 * <p>解除动作本身由 {@link MuteService#expireDue()} 上的 {@code @Audit(mute.expire)} 留痕。</p>
 */
@Component
public class MuteExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(MuteExpiryJob.class);

    private final MuteService muteService;

    public MuteExpiryJob(MuteService muteService) {
        this.muteService = muteService;
    }

    /** 每 10 分钟执行一次（整点后第 0 分、10 分、…）。 */
    @Scheduled(cron = "0 */10 * * * *")
    public void expireMutes() {
        try {
            int n = muteService.expireDue();
            if (n > 0) {
                log.info("禁言到期解除任务完成: {} 条", n);
            }
        } catch (Exception e) {
            log.warn("禁言到期解除任务失败: {}", e.toString());
        }
    }
}
