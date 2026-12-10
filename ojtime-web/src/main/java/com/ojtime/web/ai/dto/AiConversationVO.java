package com.ojtime.web.ai.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 会话列表项（GET /api/ai/conversations）。 */
@Data
public class AiConversationVO {

    private Long id;

    /** 会话标题 */
    private String title;

    /** 可空：会话关联题目内部 id */
    private Long problemId;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 最后一条消息预览（已截断，便于列表展示） */
    private String lastMessage;

    /** 最后一条消息角色：user / assistant */
    private String lastRole;
}
