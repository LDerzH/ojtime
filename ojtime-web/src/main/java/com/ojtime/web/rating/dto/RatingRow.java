package com.ojtime.web.rating.dto;

import lombok.Data;

/** 积分榜内部投影（Mapper 直出）。 */
@Data
public class RatingRow {
    private Long userId;
    private String username;
    private String realname;
    /** 总分（未缩放）。 */
    private Double totalScore;
    /** 展示值（缩放后）。 */
    private Long displayValue;
    /** 窗口内去重题目数（并列排序用）。 */
    private Integer windowProblemCount;
    /** 百分位排名（0~100，越小越靠前）。 */
    private Double percentile;
    /** 段位键。 */
    private String tierKey;
}
