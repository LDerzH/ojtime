package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 定制徽章驳回请求体（阶段60）。
 */
@Data
public class BadgeRejectRequest {

    /** 驳回理由（必填，≤255 字符） */
    private String reason;
}
