package com.ojtime.web.ai.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 单条历史消息（GET /api/ai/history、GET /api/ai/conversations/{id}）。 */
@Data
public class AiMessageVO {

    private Long id;

    /** user / assistant */
    private String role;

    private String content;

    /** 可空：关联题目内部 id（记在 user 侧） */
    private Long problemId;

    /** 可空（阶段163）：所属会话 id */
    private Long conversationId;

    private OffsetDateTime createdAt;

    /** 可空（阶段214）：模型思考过程（推理模型的 reasoning_content），前端折叠展示 */
    private String reasoning;
}
