package com.ojtime.web.ai.dto;

import lombok.Data;

/** 管理端 · AI 使用汇总（GET /api/admin/ai/summary）。 */
@Data
public class AdminAiSummaryVO {

    /** 用过 AI 的用户数 */
    private long totalUsers;

    /** 未删会话总数 */
    private long totalConversations;

    /** 今日提问总数（role=user） */
    private long todayCount;
}
