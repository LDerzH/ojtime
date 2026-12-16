package com.ojtime.web.ai.teacher.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 站点 AI 授权（表 teacher_ai_grant）：被授权教师可用站点共享 ai.providers。 */
@Data
@TableName("teacher_ai_grant")
public class TeacherAiGrant {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private Long grantedBy;

    private OffsetDateTime createdAt;
}
