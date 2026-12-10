package com.ojtime.web.aimaker.dto;

import java.util.List;

/**
 * 发送对话消息请求体（POST /api/ai-maker/session/{id}/message）（173）。
 *
 * @param content       消息文本（非空）
 * @param attachmentIds 附件文件 id 列表（可空；仅作对话参考，不入题库）
 */
public record SendMessageRequest(String content, List<Long> attachmentIds) {
}
