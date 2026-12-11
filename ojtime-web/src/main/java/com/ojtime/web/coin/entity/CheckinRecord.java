package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 签到记录（user_id + checkin_date 唯一，一天一次）。
 */
@Data
@TableName("checkin_record")
public class CheckinRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private LocalDate checkinDate;

    /** 连续签到天数 */
    private Integer continuousDays;

    /** 本次签到奖励哇点数 */
    private Integer rewardAmount;

    /** 本次签到运势（0-6，对应 7 档运势） */
    private Integer luck;

    private String luckName;
    private String luckColor;
    private String luckDesc;

    private OffsetDateTime createdAt;
}
