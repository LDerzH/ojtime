package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 用户互赠结果。
 */
@Data
public class GiftResultVO {

    /** 赠送方余额（扣款后） */
    private long fromBalance;

    /** 接收方余额（入账后） */
    private long toBalance;
}
