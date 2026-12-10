package com.ojtime.web.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 答疑消息。字段与 schema-stage24-ai.sql / schema-stage163-ai-conversation.sql 保持一致。
 *
 * <p>role 取值：{@code user}（用户提问）/ {@code assistant}（AI 回复）。
 * problem_id 记在 user 侧，表示该次提问关联的题目内部 id。</p>
 *
 * <p>conversation_id（阶段163）：该消息所属会话 ai_conversation.id；老数据可为 NULL
 * （迁移脚本会归入「历史对话」）。</p>
 */
@Data
@TableName("ai_message")
public class AiMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 提问用户 users.id */
    private Long userId;

    /** 角色：user / assistant */
    private String role;

    /** 正文 */
    private String content;

    /** 可空：关联题目内部 id（problem.id），记在 user 侧 */
    private Long problemId;

    /** 可空（阶段163）：所属会话 ai_conversation.id */
    private Long conversationId;

    /**
     * 可空（阶段214）：模型思考过程（推理模型的 reasoning_content）。
     * 前端折叠展示「思考过程」，与正文分开存。
     */
    private String reasoning;

    private OffsetDateTime createdAt;
}
