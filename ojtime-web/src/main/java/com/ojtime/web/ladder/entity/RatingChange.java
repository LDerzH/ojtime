package com.ojtime.web.ladder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 天梯分单场涨跌明细。字段与 {@code schema-ladder.sql} 的 {@code rating_change} 表一致。
 *
 * <p>唯一键 {@code (user_id, contest_id)} 保证同一场比赛同一用户只结算一次（重算会先清空）。</p>
 */
@Data
@TableName("duel_rating_change")
public class RatingChange {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("user_id")
    private Long userId;

    @TableField("contest_id")
    private Long contestId;

    @TableField("old_rating")
    private Integer oldRating;

    @TableField("new_rating")
    private Integer newRating;

    /** 本场变化（new - old）。 */
    private Integer delta;

    /** 本场名次（1 起；仅在有效提交者之间排名）。 */
    private Integer rank;

    /** 本场有效参赛人数。 */
    private Integer participants;

    @TableField("computed_at")
    private OffsetDateTime computedAt;
}
