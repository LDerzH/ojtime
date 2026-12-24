package com.ojtime.web.teachai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 教师 AI 学情助手会话（表 teacher_ai_conversation）。
 *
 * <p>与面向学生的 {@code ai_conversation} 分表：教师助手使用教师自己的 AI 配置，
 * 不占学生答疑的每日额度，也不混入学生的对话统计。删除为软删（deleted=true）。</p>
 */
@Data
@TableName("teacher_ai_conversation")
public class TeacherAiConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属教师 users.id */
    private Long teacherId;

    /** 会话标题（新建时取首条提问截断） */
    private String title;

    /** 软删标记 */
    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
