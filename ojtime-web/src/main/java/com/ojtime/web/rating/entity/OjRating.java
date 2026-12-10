package com.ojtime.web.rating.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户 OJ 积分快照。字段与 {@code schema-oj-rating.sql} 的 {@code oj_rating} 表一致。
 *
 * <p>每日全量重算幂等覆盖写入（先清空再插）。</p>
 */
@Data
@TableName("oj_rating")
public class OjRating {

    @TableId(value = "user_id", type = IdType.INPUT)
    private Long userId;

    @TableField("problem_score")
    private Double problemScore;

    @TableField("contest_score")
    private Double contestScore;

    @TableField("behavior_score")
    private Double behaviorScore;

    @TableField("violation_score")
    private Double violationScore;

    @TableField("total_score")
    private Double totalScore;

    /** 展示值 = round(total × displayScale)。 */
    @TableField("display_value")
    private Long displayValue;

    /** 窗口内去重题目数。 */
    @TableField("window_problem_count")
    private Integer windowProblemCount;

    /** 近窗口活跃天数。 */
    @TableField("active_days")
    private Integer activeDays;

    /** 天梯 rating（比赛分来源）。 */
    @TableField("contest_rating")
    private Integer contestRating;

    /** 百分位排名（0~100，越小越靠前，0 = 第 1 名）。 */
    @TableField("percentile")
    private Double percentile;

    /** 段位键（red/orange/yellow/green/cyan/blue/purple/black）。 */
    @TableField("tier_key")
    private String tierKey;

    /** 各难度明细 JSON。 */
    @TableField("detail_json")
    private String detailJson;

    @TableField("computed_at")
    private OffsetDateTime computedAt;
}
