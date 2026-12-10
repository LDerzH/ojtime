package com.ojtime.web.rating;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * OJ 积分每日全量重算（默认 03:00）。
 *
 * <p>调度依赖应用上的 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。
 * 说明：{@code @Scheduled} 的 cron 需编译期常量，故此处固定为每日 03:00；
 * 后台 {@code rating.recalc.cron} 参数作为展示 / 预留（改时间需改代码或迁移到动态调度）。
 * 重算失败只记日志，不影响站点（fail-open）。</p>
 */
@Component
public class OjRatingRecalcJob {

    private static final Logger log = LoggerFactory.getLogger(OjRatingRecalcJob.class);

    private final OjRatingService ojRatingService;
    private final OjRatingSettings ojRatingSettings;

    public OjRatingRecalcJob(OjRatingService ojRatingService, OjRatingSettings ojRatingSettings) {
        this.ojRatingService = ojRatingService;
        this.ojRatingSettings = ojRatingSettings;
    }

    /** 每日 03:00 全量重算。 */
    @Scheduled(cron = "0 0 3 * * *")
    public void recalc() {
        try {
            if (!ojRatingSettings.load().enabled()) {
                return;
            }
            ojRatingService.recompute();
        } catch (Exception e) {
            log.warn("OJ 积分定时重算失败: {}", e.toString());
        }
    }
}
