package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 商城兑换请求体。
 */
@Data
public class ExchangeRequest {

    private Long goodsId;

    /** 兑换数量，缺省 1 */
    private Integer quantity;
}
