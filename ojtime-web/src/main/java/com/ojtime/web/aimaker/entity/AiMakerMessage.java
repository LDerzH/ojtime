package com.ojtime.web.aimaker.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 造题 · 对话消息（173）。字段与 {@code schema-ai-maker-chat.sql} 的 {@code ai_maker_message} 一致。
 *
 * <p>role：{@code user}（老师）/ {@code assistant}（造题 agent）/ {@code system}（系统事件，如「确认上传」）。</p>
 */
@Data
@TableName("ai_maker_message")
public class AiMakerMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属会话 id */
    private Long sessionId;

    /** user | assistant | system */
    private String role;

    /** 内容（assistant 为 Markdown） */
    private String content;

    /** 逗号分隔的 file_object.id（仅对话参考，不入题库）；可空 */
    private String attachmentIds;

    private OffsetDateTime createdAt;
}
