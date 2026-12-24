package com.ojtime.web.teachai.dto;

import lombok.Data;

/** 教师 AI 学情助手状态（GET /api/teacher-ai/assistant/status）。 */
@Data
public class AssistantStatusVO {

    /** own（教师自己的配置）| site（站点 AI 授权）| rule（无可用 AI）。 */
    private String mode;

    /** 是否已有可用 AI（mode != rule）。 */
    private boolean configured;

    /** 实际会使用的服务商展示名。 */
    private String providerName;

    /** 实际会使用的模型名。 */
    private String model;

    /** 给老师看的一句话说明（未配置时的引导）。 */
    private String message;
}
