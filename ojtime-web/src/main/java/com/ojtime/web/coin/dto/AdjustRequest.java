package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 管理员哇点调整请求体。
 */
@Data
public class AdjustRequest {

    private Long userId;

    /** 调整金额：正=加币，负=扣币，不能为 0 */
    private Integer amount;

    private String reason;

    /**
     * 是否计入「累计获得」：
     * <ul>
     *   <li>null / true（缺省）——正常发币，计入</li>
     *   <li>false——补发 / 补偿 / 退款：余额照加，但不抬高累计获得</li>
     * </ul>
     */
    private Boolean countTotal;
}
