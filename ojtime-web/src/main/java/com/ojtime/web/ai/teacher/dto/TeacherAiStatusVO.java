package com.ojtime.web.ai.teacher.dto;

import lombok.Data;

/** 教师 AI 配置状态。 */
@Data
public class TeacherAiStatusVO {
    /** 是否可用 AI（自己有配置 或 被授权用站点配置）。 */
    private Boolean configured;
    /** own | site | rule */
    private String mode;
    private Boolean siteGranted;
    private Boolean siteAiAvailable;
}
