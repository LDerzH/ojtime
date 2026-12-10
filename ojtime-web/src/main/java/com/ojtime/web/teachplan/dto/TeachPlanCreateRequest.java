package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 新建教学计划请求（155 Slice1）。 */
@Data
public class TeachPlanCreateRequest {
    private String title;
    private Long gradeId;
    private String term;
    private String description;
    /** site | teacher（缺省 site）。 */
    private String scope;
}
