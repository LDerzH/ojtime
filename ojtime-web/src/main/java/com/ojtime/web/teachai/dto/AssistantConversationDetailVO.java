package com.ojtime.web.teachai.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** 教师 AI 学情助手 · 会话详情（含全部消息）。 */
public record AssistantConversationDetailVO(
        Long id,
        String title,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        List<AssistantMessageVO> messages) {
}
