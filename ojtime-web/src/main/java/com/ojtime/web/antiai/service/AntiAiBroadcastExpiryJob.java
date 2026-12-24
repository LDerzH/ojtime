package com.ojtime.web.antiai.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * AI 作弊通报确认到期作废（超期未确认 → EXPIRED，不通报）。
 *
 * <p>每 10 分钟扫一次（与 MuteExpiryJob 同节奏），列表/确认路径也会懒清理。</p>
 */
@Component
public class AntiAiBroadcastExpiryJob {

    private static final Logger log = LoggerFactory.getLogger(AntiAiBroadcastExpiryJob.class);

    private final AntiAiBroadcastService broadcastService;

    public AntiAiBroadcastExpiryJob(AntiAiBroadcastService broadcastService) {
        this.broadcastService = broadcastService;
    }

    @Scheduled(cron = "2 */10 * * * *")
    public void expireBroadcasts() {
        try {
            int n = broadcastService.expireDue();
            if (n > 0) {
                log.info("AI 作弊通报确认超期作废: {} 条", n);
            }
        } catch (Exception e) {
            log.warn("AI 作弊通报确认到期任务失败: {}", e.toString());
        }
    }
}
