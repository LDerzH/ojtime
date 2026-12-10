package com.ojtime.web.rating.dto;

import lombok.Data;

/** 全量重算结果。 */
@Data
public class RecomputeResultVO {
    /** 写入的用户行数。 */
    private int users;
    /** 窗口天数。 */
    private int windowDays;
    private String computedAt;
    private long elapsedMs;
}
