package com.ojtime.web.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 额度池余额（哇点兑换得来的额外 AI 使用次数，跨天有效）。
 *
 * <p>与每日免费上限叠加：提问时先扣每日额度，超出部分扣本表 remaining。</p>
 */
@Data
@TableName("ai_credit_balance")
public class AiCreditBalance {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private Integer remaining;

    private OffsetDateTime updatedAt;
}
