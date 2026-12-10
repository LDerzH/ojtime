package com.ojtime.web.ladder.dto;

import lombok.Data;

/**
 * 天梯榜行：名次 + 用户 + 当前分 + 段位 + 最近一场涨跌。
 */
@Data
public class LadderRowVO {

    private Integer rank;

    private Long userId;

    private String username;

    private String realname;

    /** 当前 Elo 分。 */
    private Integer rating;

    /** 段位名（按当前分配置档）。 */
    private String tier;

    /** 段位配色。 */
    private String tierColor;

    /** 已结算的有效场次数。 */
    private Integer contestsCount;

    /** 最近一场结算的比赛 id（可空）。 */
    private Long lastContestId;

    /** 最近一场的涨跌（可空；无则 null）。 */
    private Integer lastDelta;

    /** 最近一场的结算时间（ISO 字符串，可空）。 */
    private String lastChangeAt;
}
