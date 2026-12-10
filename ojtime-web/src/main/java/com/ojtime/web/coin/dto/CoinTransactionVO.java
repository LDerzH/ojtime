package com.ojtime.web.coin.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 哇点流水视图对象。
 */
@Data
public class CoinTransactionVO {

    private Long id;

    /** 正=入账 负=扣减 */
    private Integer amount;

    /** 变动后余额 */
    private Long balanceAfter;

    private String reason;

    private String relatedType;

    private Long relatedId;

    private OffsetDateTime createdAt;
}
