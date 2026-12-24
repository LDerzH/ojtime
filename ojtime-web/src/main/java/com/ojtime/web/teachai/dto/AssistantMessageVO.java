package com.ojtime.web.teachai.dto;

import java.time.OffsetDateTime;

/**
 * 教师 AI 学情助手 · 单条消息。
 *
 * <p>{@code toolTrace} 仅 assistant 消息有：本轮模型调用过哪些只读工具，
 * 用于在界面上展示「查了什么」。流式生成时为 null，结束后才落库。</p>
 */
public record AssistantMessageVO(
        Long id,
        String role,
        String content,
        String reasoning,
        java.util.List<ToolTraceItem> toolTrace,
        OffsetDateTime createdAt) {

    /** 一次工具调用的展示摘要。 */
    public record ToolTraceItem(String name, String label, boolean ok, String summary) {
    }
}
