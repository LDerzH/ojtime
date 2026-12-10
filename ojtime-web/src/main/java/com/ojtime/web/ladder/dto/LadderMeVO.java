package com.ojtime.web.ladder.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 「我的天梯」VO：当前分 + 段位 + 名次 + 涨跌明细。
 */
@Data
public class LadderMeVO {

    private Long userId;

    private String username;

    private String realname;

    /** 当前 Elo 分（未上榜时 = 初始分）。 */
    private Integer rating;

    /** 初始分（配置值；用于「未上榜」时的参考）。 */
    private Integer initialRating;

    /** 段位名（按当前分配置档）。 */
    private String tier;

    /** 段位配色。 */
    private String tierColor;

    /** 已结算的有效场次数。 */
    private Integer contestsCount;

    /** 天梯名次（1 起）；未上榜为 null。 */
    private Integer rank;

    /** 是否已上天梯榜（有过至少一场有效结算）。 */
    private Boolean ranked;

    /** 天梯总人数。 */
    private Integer totalRated;

    /** 「这分怎么算的」说明文案。 */
    private String note;

    /** 涨跌明细（按时间倒序，最多 100 条）。 */
    private List<RatingChangeVO> changes = new ArrayList<>();
}
