package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

/** 教师个人 AI 配置条目回显（apiKey 只给掩码）。 */
@Data
public class TeacherAiConfigItemVO {
    private Long id;
    private String name;
    private String baseUrl;
    private String model;
    private Boolean enabled;
    /** 掩码后的 apiKey（如 sk-****abcd）；未设置为空串。 */
    private String apiKeyMasked;
    private Boolean hasApiKey;
    private Integer sortOrder;
}
