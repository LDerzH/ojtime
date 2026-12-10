package com.ojtime.web.rating.dto;

import lombok.Data;

/** 单难度构成明细。 */
@Data
public class DifficultyDetailVO {
    /** 难度（0~10；null = 未评定）。 */
    private Integer difficulty;
    /** 窗口内去重题数。 */
    private Integer count;
    /** 单题权重 W[d]。 */
    private Double weight;
    /** 线性阈值 N[d]。 */
    private Integer threshold;
    /** 本档得分 = W[d] × F(n)。 */
    private Double score;
}
