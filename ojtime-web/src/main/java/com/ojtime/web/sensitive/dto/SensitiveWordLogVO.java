package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 敏感词改动留档行。 */
@Data
public class SensitiveWordLogVO {

    private Long id;

    private String action;

    private String word;

    private Integer level;

    private String beforeValue;

    private String afterValue;

    private String remark;

    private Long operatorId;

    private String operatorName;

    private OffsetDateTime createdAt;
}
