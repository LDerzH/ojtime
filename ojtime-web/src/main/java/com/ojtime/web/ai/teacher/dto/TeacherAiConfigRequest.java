package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

/** 保存教师个人 AI 配置。apiKey 为空 / 仅掩码 = 保留原值。 */
@Data
public class TeacherAiConfigRequest {
    private String name;
    private String baseUrl;
    private String apiKey;
    private String model;
    private Boolean enabled;
}
