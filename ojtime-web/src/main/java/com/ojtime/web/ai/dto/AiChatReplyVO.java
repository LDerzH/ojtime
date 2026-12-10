package com.ojtime.web.ai.dto;

import lombok.Data;

/** 提问响应体（POST /api/ai/chat）：{ reply, provider, model, conversationId }。 */
@Data
public class AiChatReplyVO {

    /** AI 回复正文（markdown） */
    private String reply;

    /** 实际应答的服务商名（failover 后） */
    private String provider;

    /** 实际应答的模型名 */
    private String model;

    /** 本次问答所属会话 id（阶段163；前端用于维护「当前会话」） */
    private Long conversationId;

    /** 模型思考过程（阶段214，可空）：推理模型返回的 reasoning_content，前端折叠展示 */
    private String reasoning;

    public AiChatReplyVO() {
    }

    public AiChatReplyVO(String reply, String provider, String model) {
        this.reply = reply;
        this.provider = provider;
        this.model = model;
    }

    public AiChatReplyVO(String reply, String provider, String model, Long conversationId) {
        this.reply = reply;
        this.provider = provider;
        this.model = model;
        this.conversationId = conversationId;
    }

    public AiChatReplyVO(String reply, String reasoning, String provider, String model, Long conversationId) {
        this.reply = reply;
        this.reasoning = reasoning;
        this.provider = provider;
        this.model = model;
        this.conversationId = conversationId;
    }
}
