package com.ojtime.web.ai.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 单个会话详情（GET /api/ai/conversations/{id}）。 */
@Data
public class AiConversationDetailVO {

    private Long id;

    private String title;

    /** 可空：会话关联题目内部 id */
    private Long problemId;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 该会话全部消息（按 id 升序） */
    private List<AiMessageVO> messages = new ArrayList<>();
}
