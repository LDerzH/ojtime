package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 班级某阶段的状态（155 Slice1）。 */
@Data
public class ClazzTeachPlanStageVO {
    private Integer seq;
    private String title;
    private String objective;
    /** pending | running | passed（Slice1 主要来自 teach_stage_progress）。 */
    private String status;
    /** 该阶段对应的训练 plan id（可空）。 */
    private Long trainPlanId;
    /** 当 current_stage_seq 指向它时为 true。 */
    private Boolean current;
}
