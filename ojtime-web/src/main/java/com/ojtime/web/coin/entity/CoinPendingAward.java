package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛内首次 AC 的「待发放哇点」。
 *
 * <p>背景：OI 比赛中若实时发币，选手可通过哇点余额变化推断自己是否 AC，等于泄露判题结果。</p>
 *
 * <p>因此比赛内的首 AC 只登记一条 PENDING 记录，等该场比赛结束后由结算逻辑统一入账。</p>
 */
@Data
@TableName("coin_pending_award")
public class CoinPendingAward {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_SETTLED = "SETTLED";
    public static final String STATUS_SKIPPED = "SKIPPED";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long problemId;

    private Long contestId;

    /** 触发首 AC 的提交 id（便于排查） */
    private Long recordId;

    /** 待发放数量 */
    private Integer amount;

    private String reason;

    /** PENDING / SETTLED / SKIPPED */
    private String status;

    private OffsetDateTime settledAt;

    private OffsetDateTime createdAt;
}
