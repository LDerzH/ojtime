package com.ojtime.web.coin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 首次 AC 去重表（user_id + problem_id 唯一）。
 * 仅用于保证「每题只发一次首次通过奖励」，重判/重跑不重复发币。
 */
@Data
@TableName("coin_first_ac")
public class CoinFirstAc {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long problemId;

    private OffsetDateTime createdAt;
}
