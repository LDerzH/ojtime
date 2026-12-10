package com.ojtime.web.plan.dto;

import lombok.Data;

/** 题目-知识点标签关系行（只读投影）。 */
@Data
public class PlanProblemTagRow {

    private Long problemId;
    private Long tagId;
}
