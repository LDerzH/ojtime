package com.ojtime.web.coin.dto;

import lombok.Data;

/**
 * 签到结果（签到成功后返回，对齐 HydroOJ checkin 只记连续天数、不发币）。
 */
@Data
public class CheckinResultVO {

    /** 连续签到天数（签到后） */
    private int continuous;

    /** 本次签到是否成功 */
    private boolean checkedIn;

    /** 本次签到运势（0-6 内置；>=100 为站长设置的自定义档位值） */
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
