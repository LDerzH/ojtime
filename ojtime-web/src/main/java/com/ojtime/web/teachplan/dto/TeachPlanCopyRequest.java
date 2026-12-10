package com.ojtime.web.teachplan.dto;

import lombok.Data;

/**
 * 复制教学计划请求（157 Slice3）。
 *
 * <p>从已有计划复制出一份新计划（含全部阶段）。字段均可空：
 * 标题缺省为「原标题（副本）」；学期/年级缺省沿用源计划；范围缺省 teacher（个人）。</p>
 */
@Data
public class TeachPlanCopyRequest {
    private String title;
    private String term;
    private Long gradeId;
    /** site | teacher（缺省 teacher）。 */
    private String scope;
}
