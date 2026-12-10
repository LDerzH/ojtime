package com.ojtime.web.report.dto;

import lombok.Data;

/**
 * 举报请求体。
 *
 * <p>所有登录用户均可举报；{@code targetType} 取值 {@code discussion} | {@code reply}。</p>
 */
@Data
public class ReportCreateRequest {

    /** 目标类型：discussion | reply | pm（pm 目标 id = pm_message.id） */
    private String targetType;

    /** 目标 id */
    private Long targetId;

    /** 举报原因（必填，≤255 字符） */
    private String reason;
}
