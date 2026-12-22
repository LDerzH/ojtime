package com.ojtime.web.solution.dto;

import lombok.Data;

/**
 * 题解审核请求体（POST /api/solutions/{id}/review）。
 *
 * <ul>
 *   <li>{@code action}：{@code approve}（通过）或 {@code reject}（驳回）。</li>
 *   <li>{@code reason}：驳回时必须非空（作者可见）。</li>
 * </ul>
 */
@Data
public class SolutionReviewRequest {

    /** 审核动作：approve / reject */
    private String action;

    /** 驳回理由（reject 时必填，最长 500 字符） */
    private String reason;

    private String expectedVersion;
}
