package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 哇点中心概览（余额 / 累计 / 今日签到状态 / 连续天数）。
 */
@Data
public class CoinMeVO {

    /** 当前余额 */
    private long balance;

    /** 累计获得 */
    private long total;

    /** 今日是否已签到 */
    private boolean todayCheckedIn;

    /** 连续签到天数 */
    private int continuous;

    /** 哇点互赠功能是否开启 */
    private boolean giftEnabled;
}
