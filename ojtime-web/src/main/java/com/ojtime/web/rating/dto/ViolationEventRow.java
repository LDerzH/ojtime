package com.ojtime.web.rating.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 违规事件（敏感词命中）。 */
@Data
public class ViolationEventRow {
    private Long userId;
    /** text / image */
    private String source;
    private OffsetDateTime createdAt;
    private Long eventId;
    private String scope;
}
