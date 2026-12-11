package com.ojtime.web.rating.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 举报成立事件（归属到内容作者）。 */
@Data
public class RatingEventRow {
    private Long userId;
    private OffsetDateTime createdAt;
    private Long targetId;
    private String targetType;
    private Long discussionId;
    private String discussionTitle;
}
