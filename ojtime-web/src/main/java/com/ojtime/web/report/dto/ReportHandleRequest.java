package com.ojtime.web.report.dto;

import lombok.Data;

/**
 * 处理举报请求体。
 *
 * <p>{@code action} 取值 {@code delete}（删除被举报内容并置为 resolved）
 * 或 {@code ignore}（忽略并置为 ignored）。</p>
 */
@Data
public class ReportHandleRequest {

    /** delete | ignore */
    private String action;

    private String reason;
}
