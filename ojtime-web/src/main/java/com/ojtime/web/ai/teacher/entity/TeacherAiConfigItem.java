package com.ojtime.web.ai.teacher.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 教师个人 AI 配置条目（表 teacher_ai_config_item）。
 *
 * <p>同一教师可保存多条，按 {@code sortOrder} 升序优先使用（前面的先用，失败再试下一条）；
 * apiKey 以 AES-GCM 密文存储。</p>
 */
@Data
@TableName("teacher_ai_config_item")
public class TeacherAiConfigItem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String name;

    private String baseUrl;

    /** AES-GCM 密文（Base64）。绝不存明文、绝不落日志。 */
    private String apiKeyEnc;

    private String model;

    private Boolean enabled;

    private Integer sortOrder;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
