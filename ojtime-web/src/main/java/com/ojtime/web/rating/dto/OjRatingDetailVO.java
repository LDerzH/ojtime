package com.ojtime.web.rating.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 单用户 OJ 积分构成明细（个人主页 / 我的积分）。 */
@Data
public class OjRatingDetailVO {
    private Long userId;
    private String username;
    private String realname;

    /** 积分功能是否启用。 */
    private Boolean enabled;

    /** 总分（未缩放）。 */
    private Double totalScore;
    /** 展示值（曲线映射到 0~max，默认 0~1000）。 */
    private Long displayValue;
    /** 分档颜色键（红/橙/黄/绿/青/蓝/紫/黑）。 */
    private String tier;
    /** 百分位排名（0~100，越小越靠前）。 */
    private Double percentile;

    private Double problemScore;
    private Double contestScore;
    private Double behaviorScore;
    private Double violationScore;

    private Integer windowProblemCount;
    private Integer activeDays;
    private Integer contestRating;

    /** 窗口天数。 */
    private Integer windowDays;

    private String computedAt;

    /** 各难度明细。 */
    private List<DifficultyDetailVO> difficulties = new ArrayList<>();

    /** 「怎么涨分」提示。 */
    private String note;
}
