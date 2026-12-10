package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 敏感词行（管理端展示）。 */
@Data
public class SensitiveWordVO {

    private Long id;

    private String word;

    /** 1=提示 2=拦截 3=硬拦 */
    private Integer level;

    private Boolean enabled;

    private String category;

    private String remark;

    private Long createdBy;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
