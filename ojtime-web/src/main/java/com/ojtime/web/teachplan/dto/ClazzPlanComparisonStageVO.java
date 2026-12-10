package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 多班对比 · 某班级某阶段的状态（157 Slice3）。 */
@Data
public class ClazzPlanComparisonStageVO {
    private Integer seq;
    private String title;
    /** pending | running | passed */
    private String status;
    private Long trainPlanId;
    private String trainPlanTitle;
}
