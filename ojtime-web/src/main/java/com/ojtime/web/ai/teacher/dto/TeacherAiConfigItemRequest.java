package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

/** 新建/更新一条个人 AI 配置。更新时 apiKey 为空或仅掩码 = 保留原值。 */
@Data
public class TeacherAiConfigItemRequest {
    private String name;
    private String baseUrl;
    private String apiKey;
    private String model;
    private Boolean enabled;
}
