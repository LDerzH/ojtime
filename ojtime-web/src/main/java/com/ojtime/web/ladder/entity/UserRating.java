package com.ojtime.web.ladder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户天梯分（Elo 积分）。字段与 {@code schema-ladder.sql} 的 {@code user_rating} 表一致。
 *
 * <p>行在「首次有效结算」时创建（用当前配置的初始分兜底）；未参与过任何有效比赛的用户没有行，不上天梯榜。</p>
 */
@Data
@TableName("duel_user_rating")
public class UserRating {

    /** 用户 id（主键） */
    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    /** 当前 Elo 分。 */
    private Integer rating;

    /** 已参与结算的有效场次数。 */
    @TableField("contests_count")
    private Integer contestsCount;

    /** 最近一次结算的比赛 id（可空）。 */
    @TableField("last_contest_id")
    private Long lastContestId;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
