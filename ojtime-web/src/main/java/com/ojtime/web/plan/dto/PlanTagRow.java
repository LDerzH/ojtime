package com.ojtime.web.plan.dto;

import lombok.Data;

/** 标签原始行（导入用只读投影：tag + 在用题数）。 */
@Data
public class PlanTagRow {

    private Long tagId;
    private String name;
    private String dimension;
    private Integer level;
    private Boolean isLeaf;
    private Long parentId;
    private Integer sortOrder;
    private String path;
    private Long problemCount;
}
