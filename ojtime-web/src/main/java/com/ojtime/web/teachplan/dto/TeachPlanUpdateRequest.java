package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 编辑教学计划（标题/年级/学期/说明/范围，155 Slice1）。 */
@Data
public class TeachPlanUpdateRequest {
    private String title;
    private Long gradeId;
    private String term;
    private String description;
    private String scope;
}
