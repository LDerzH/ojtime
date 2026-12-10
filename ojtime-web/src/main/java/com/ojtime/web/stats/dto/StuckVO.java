package com.ojtime.web.stats.dto;

import lombok.Data;

/**
 * 卡点（同一题 ≥2 次 WA 且未 AC）。
 */
@Data
public class StuckVO {

    private Long problemId;

    private String pid;

    private String title;

    /** 该题 WA 次数 */
    private Integer waCount;
}
