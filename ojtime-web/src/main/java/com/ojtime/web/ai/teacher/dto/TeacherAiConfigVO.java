package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

/** 教师个人 AI 配置回显（apiKey 只给掩码）。 */
@Data
public class TeacherAiConfigVO {
    private String name;
    private String baseUrl;
    private String model;
    private Boolean enabled;
    /** 掩码后的 apiKey（如 sk-****abcd）；未配置为空串。 */
    private String apiKeyMasked;
    private Boolean hasApiKey;
    /** own=用自己的配置 | site=被授权用站点配置 | none=未配置 */
    private String mode;
}
