package com.ojtime.web.plan.dto;

import lombok.Data;

/** 题目简要投影（导入 / 标注列表用）。 */
@Data
public class PlanProblemBriefRow {

    private Long problemId;
    private String pid;
    private String title;
    private Integer difficulty;
}
