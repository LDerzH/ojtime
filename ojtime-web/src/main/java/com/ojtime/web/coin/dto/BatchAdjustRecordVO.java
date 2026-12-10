package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 批量发币单条解析结果。
 */
@Data
public class BatchAdjustRecordVO {

    private String username;

    private Long userId;

    /** 调整金额（正=加，负=扣） */
    private Integer amount;

    private String reason;

    /** 是否执行成功（draft 预览时恒为 false 或 null） */
    private Boolean ok;

    public static BatchAdjustRecordVO of(String username, Long userId, Integer amount, String reason) {
        BatchAdjustRecordVO r = new BatchAdjustRecordVO();
        r.setUsername(username);
        r.setUserId(userId);
        r.setAmount(amount);
        r.setReason(reason);
        return r;
    }
}
