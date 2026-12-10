package com.ojtime.web.problem.dto;

import lombok.Data;

/** 题目反向引用：训练计划节点项（节点 + 所属训练计划）。 */
@Data
public class ProblemTrainNodeRefVO {
    /** train_node 主键 */
    private Long nodeId;
    /** 节点名称（第 seq 次课的标题） */
    private String nodeTitle;
    /** 所属训练计划 id（train_plan 主键） */
    private Long planId;
    /** 所属训练计划标题 */
    private String planTitle;
}
