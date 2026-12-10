package com.ojtime.web.ladder.dto;

import lombok.Data;

/**
 * 单场涨跌明细（某用户 / 某比赛）。
 */
@Data
public class RatingChangeVO {

    private Long contestId;

    private String contestTitle;

    private Integer oldRating;

    private Integer newRating;

    private Integer delta;

    /** 本场名次（1 起）。 */
    private Integer rank;

    /** 本场有效参赛人数。 */
    private Integer participants;

    /** 结算时间（ISO 字符串）。 */
    private String computedAt;
}
