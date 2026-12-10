package com.ojtime.web.rating.dto;

import lombok.Data;

/** 「用户 × 难度」窗口内首次 AC 去重计数（Mapper 直出）。 */
@Data
public class FirstAcDifficultyRow {
    private Long userId;
    /** 难度（可空 = 未评定）。 */
    private Integer difficulty;
    private Long cnt;
}
