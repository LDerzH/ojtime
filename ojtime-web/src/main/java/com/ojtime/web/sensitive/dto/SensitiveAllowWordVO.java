package com.ojtime.web.sensitive.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 豁免词行。 */
@Data
public class SensitiveAllowWordVO {

    private Long id;

    private String word;

    private String remark;

    private Long createdBy;

    private OffsetDateTime createdAt;
}
