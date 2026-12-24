package com.ojtime.web.teachai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 教师 AI 学情助手消息（表 teacher_ai_message）。
 *
 * <p>只持久化 user / assistant 两种消息；助手消息的 {@code toolTrace} 存本轮
 * 只读工具调用摘要（JSON 数组，元素 {name,label,ok,summary}），用于历史回看。</p>
 */
@Data
@TableName("teacher_ai_message")
public class TeacherAiMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    /** 所属教师 users.id */
    private Long teacherId;

    /** user | assistant */
    private String role;

    private String content;

    /** 模型思考过程（可空，推理模型才有） */
    private String reasoning;

    /** 本轮工具调用摘要 JSON（仅 assistant，可空） */
    private String toolTrace;

    private OffsetDateTime createdAt;
}
