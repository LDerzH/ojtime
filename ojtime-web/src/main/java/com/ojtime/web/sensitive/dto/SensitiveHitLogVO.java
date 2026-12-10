package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 敏感词命中日志行（管理端展示）。 */
@Data
public class SensitiveHitLogVO {

    private Long id;

    private Long userId;

    /** 用户名（回填，便于人读） */
    private String username;

    private String word;

    /** 1=提示 2=拦截 3=硬拦 */
    private Integer level;

    private String scope;

    private String contentExcerpt;

    /** block / replace / hint */
    private String action;

    /** 命中来源：text=正文 / image=图片 OCR */
    private String source;

    /** 触发自动禁言时的 user_mute.id */
    private Long muteId;

    private OffsetDateTime createdAt;
}
