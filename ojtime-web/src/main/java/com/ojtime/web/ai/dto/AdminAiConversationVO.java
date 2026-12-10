package com.ojtime.web.ai.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 管理端 · 某用户的会话行（GET /api/admin/ai/users/{userId}/conversations）。 */
@Data
public class AdminAiConversationVO {

    private Long id;

    private String title;

    /** 可空：关联题目内部 id */
    private Long problemId;

    /** 消息数 */
    private long messageCount;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
