package com.ojtime.web.rating.dto;

import lombok.Data;

/** 积分榜行（对外）。 */
@Data
public class OjRatingEntryVO {
    /** 名次（1 起；班内榜时按班内重新编号）。 */
    private int rank;
    private Long userId;
    private String username;
    private String realname;
    /** 是否被标记为作弊者：true 时用户名显示为灰色 */
    private Boolean flaggedCheater;
    /** OJ 积分展示值（= 曲线映射到 0~max，默认 0~1000）。 */
    private Long value;
    /** 窗口内去重题目数（可选展示）。 */
    private Integer windowProblemCount;
    /** 分档颜色键（红/橙/黄/绿/青/蓝/紫/黑 依展示值分档；后端统一计算）。 */
    private String tier;
    /** 百分位排名（0~100，越小越靠前）。 */
    private Double percentile;
}
