package com.ojtime.web.teachai.dto;

import lombok.Data;

/** 教师 AI 学情助手提问请求体（POST /api/teacher-ai/assistant/chat/stream）。 */
@Data
public class AssistantChatRequest {

    /** 可空：续聊的会话 id；不传 / 非本人 / 已删 → 新建会话。 */
    private Long conversationId;

    /** 本次提问内容。 */
    private String content;
}
