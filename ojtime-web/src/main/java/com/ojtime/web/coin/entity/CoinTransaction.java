package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 哇点流水。字段与 schema-stage13-coin.sql 保持一致。
 *
 * <p>amount 正数=入账（首次 AC / 签到 / 管理员调整），负数=扣减（商城兑换 / 调整）。
 * related_type：PROBLEM / CHECKIN / GOODS / ADJUST。</p>
 */
@Data
@TableName("coin_transaction")
public class CoinTransaction {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 正=入账 负=扣减 */
    private Integer amount;

    /** 变动后余额 */
    /** 变动后余额（阶段54：改用 Long 防溢出） */
    private Long balanceAfter;

    private String reason;

    private String relatedType;

    private Long relatedId;

    private Long operatorId;

    private OffsetDateTime createdAt;
}
