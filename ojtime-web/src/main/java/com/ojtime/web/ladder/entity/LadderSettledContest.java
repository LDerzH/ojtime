package com.ojtime.web.ladder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 天梯已结算比赛标记。字段与 {@code schema-ladder.sql} 的 {@code ladder_settled_contest} 表一致。
 *
 * <p>插入即「占位」：{@code ON CONFLICT DO NOTHING} 让并发结算只有一方成功，作为幂等兜底。
 * 因人数不足而跳过的比赛也会写入（{@code applied=false}），避免每次查询反复扫描。</p>
 */
@Data
@TableName("ladder_settled_contest")
public class LadderSettledContest {

    @TableId(value = "contest_id", type = IdType.INPUT)
    private Long contestId;

    /** 本场有效参赛人数。 */
    private Integer participants;

    /** 是否真正产生了积分变化（false = 因人数不足等原因跳过）。 */
    private Boolean applied;

    /** 备注（如「参赛人数不足」）。 */
    private String note;

    @TableField("computed_at")
    private OffsetDateTime computedAt;
}
