package com.ojtime.web.ai.dto;

import lombok.Data;

import java.util.List;

/** 提问请求体（POST /api/ai/chat）。 */
@Data
public class AiChatRequest {

    /** 对话历史（按时间升序；最后一条应为本次提问）。 */
    private List<ChatMessage> messages;

    /** 可空：关联题目内部 id（problem.id），用于把题面作上下文注入。 */
    private Long problemId;

    /**
     * 可空（阶段163）：续聊的会话 id。
     *
     * <p>传了且属于本人且未删除 → 归入该会话；否则（未传 / 非法 / 非本人 / 已删）
     * → 新建一个会话。</p>
     */
    private Long conversationId;
}
