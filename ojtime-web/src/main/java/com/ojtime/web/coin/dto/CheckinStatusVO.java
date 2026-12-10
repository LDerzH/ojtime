package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 签到状态（今日是否已签 + 连续天数）。
 */
@Data
public class CheckinStatusVO {

    private boolean todayCheckedIn;

    /** 连续签到天数（今日已签则含今日；未签则为截至昨天的连续天数） */
    private int continuous;

    /** 今日运势（0-6 内置；>=100 自定义；今日未签到为 -1） */
    private int luck;

    /** 累计签到天数 */
    private long totalDays;

    /** 运势名称（自定义绑定时返回；内置档位为 null，前端按 luck 映射） */
    private String luckName;

    /** 运势颜色（自定义绑定时返回） */
    private String luckColor;

    /** 运势文案（自定义绑定时返回） */
    private String luckDesc;
}
