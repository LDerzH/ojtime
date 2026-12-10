package com.ojtime.web.badge.dto;

import lombok.Data;

/**
 * 每枚徽章获得人数投影（管理页用）。
 */
@Data
public class BadgeCountRow {

    private String badgeKey;

    private Long cnt;
}
