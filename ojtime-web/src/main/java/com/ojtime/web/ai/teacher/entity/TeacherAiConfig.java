package com.ojtime.web.ai.teacher.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 教师个人 AI 配置（表 teacher_ai_config，user_id 唯一）。apiKey 以 AES-GCM 密文存储。 */
@Data
@TableName("teacher_ai_config")
public class TeacherAiConfig {

    @TableId(type = IdType.INPUT)
    private Long userId;

    private String name;

    private String baseUrl;

    /** AES-GCM 密文（Base64）。绝不存明文、绝不落日志。 */
    private String apiKeyEnc;

    private String model;

    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
