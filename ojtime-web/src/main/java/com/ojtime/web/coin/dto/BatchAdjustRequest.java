package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 批量发币请求体（教师/管理员）。
 */
@Data
public class BatchAdjustRequest {

    /** 批量文本，每行 `用户名,数量,说明`（逗号或 tab 分隔），数量 0 跳过 */
    private String coins;

    /** 是否仅预览（true 时只返回解析结果，不落库） */
    private Boolean draft;

    /**
     * 是否计入「累计获得」：
     * <ul>
     *   <li>null / true（缺省）——正常发币，计入</li>
     *   <li>false——补发 / 补偿 / 退款：余额照加，但不抬高累计获得</li>
     * </ul>
     */
    private Boolean countTotal;
}
