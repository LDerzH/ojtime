package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 计划版本快照（表 train_plan_version）：采纳建议后版本化留痕（下一课次生效）。 */
@Data
@TableName("train_plan_version")
public class TrainPlanVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    private Integer version;

    private String reason;

    /** 该版本节点快照（JSON 字符串）。 */
    private String snapshot;

    /** 节点数（冗余统计）。 */
    private Integer nodeCount;

    private Long todoId;

    private Long createdBy;

    private OffsetDateTime createdAt;
}
