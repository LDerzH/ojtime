package com.ojtime.web.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 答疑会话（对话历史分组，阶段163）。
 *
 * <p>字段与 schema-stage163-ai-conversation.sql 保持一致。</p>
 *
 * <p>一个用户可有多个会话；ai_message.conversation_id 指向本表。删除为软删
 * （deleted=true），数据保留。</p>
 */
@Data
@TableName("ai_conversation")
public class AiConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属用户 users.id */
    private Long userId;

    /** 会话标题（新建时取首条提问截断；保留后续改名能力） */
    private String title;

    /** 可空：会话关联题目内部 id（problem.id） */
    private Long problemId;

    /** 软删标记（true 表示已删除，列表不展示） */
    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
