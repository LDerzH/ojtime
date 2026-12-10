package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 训练节点（表 train_node）：第 seq 次课。 */
@Data
@TableName("train_node")
public class TrainNode {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    private Integer seq;

    private String title;

    private String target;

    /** 解锁规则（P1 仅存文本/枚举，如 none / after_prev）。 */
    private String unlock;

    private String status;

    /** 截止日期；null 表示无截止。 */
    private OffsetDateTime deadline;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
