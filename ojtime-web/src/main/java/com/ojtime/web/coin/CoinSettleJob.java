package com.ojtime.web.coin;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 比赛结束后统一发放哇点（OI 赛中盲测配套）。
 *
 * <p>背景：比赛中若实时发币，选手可通过哇点余额变化推断自己是否 AC，等于泄露判题结果。
 * 因此比赛内首 AC 只登记为待发放，比赛结束后由本任务统一入账。</p>
 *
 * <p>每 5 分钟扫描一次：找出「比赛已结束但仍有 PENDING 待发放」的记录并结算。
 * 结算本身幂等（已 SETTLED 的不再处理）。</p>
 *
 * <p>调度依赖 {@code @EnableScheduling}（见 {@code config.SchedulingConfig}）。</p>
 */
@Component
public class CoinSettleJob {

    private static final Logger log = LoggerFactory.getLogger(CoinSettleJob.class);

    private final CoinService coinService;

    public CoinSettleJob(CoinService coinService) {
        this.coinService = coinService;
    }

    /** 每 5 分钟执行一次（整点后第 0、5、10… 分）。 */
    @Scheduled(cron = "0 */5 * * * *")
    public void settleEndedContests() {
        try {
            int n = coinService.settleAllEndedContests();
            if (n > 0) {
                log.info("比赛结束后哇点统一发放完成，共 {} 条", n);
            }
        } catch (Exception e) {
            log.warn("比赛哇点结算失败（不影响其它任务）: {}", e.getMessage());
        }
    }
}
