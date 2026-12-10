package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 节点-题目（表 train_node_problem）。 */
@Data
@TableName("train_node_problem")
public class TrainNodeProblem {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long nodeId;

    private Long problemId;

    /** true=必做 / false=选做。 */
    private Boolean required;

    private String target;

    private Integer sortOrder;

    private OffsetDateTime createdAt;
}
