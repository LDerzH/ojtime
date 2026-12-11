package com.ojtime.web.rating.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 禁言事件（违规扣分数据源）。 */
@Data
public class MuteEventRow {
    private Long userId;
    private OffsetDateTime mutedAt;
    private Long eventId;
    private String scope;
}
