package com.ojtime.web.teachai.dto;

import java.time.OffsetDateTime;

/** 教师 AI 学情助手 · 会话列表项。 */
public record AssistantConversationVO(
        Long id,
        String title,
        String lastMessage,
        String lastRole,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
