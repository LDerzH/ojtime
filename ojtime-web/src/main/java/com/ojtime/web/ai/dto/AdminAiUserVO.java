package com.ojtime.web.ai.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 管理端 · AI 使用用户行（GET /api/admin/ai/users）。
 *
 * <p>以「用过 AI 的用户」为主视角聚合。</p>
 */
@Data
public class AdminAiUserVO {

    private Long userId;

    private String username;

    /** 实名（未实名时为空） */
    private String realname;

    /** 会话数（未删的 ai_conversation 数） */
    private long conversationCount;

    /** 消息数（该用户全部 ai_message 数） */
    private long messageCount;

    /** 今日提问数（role=user 且今天） */
    private long todayCount;

    /** 最后使用时间（该用户最新一条消息时间） */
    private OffsetDateTime lastUsedAt;
}
