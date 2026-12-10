package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 班级当前挂载的教学计划 + 各阶段状态（155 Slice1）。 */
@Data
public class ClazzTeachPlanVO {
    private Long clazzId;
    private String clazzName;
    /** 未挂载时为 null。 */
    private Long teachPlanId;
    private String teachPlanTitle;
    private String teachPlanTerm;
    private Integer currentStageSeq;
    private Integer stageCount;
    private List<ClazzTeachPlanStageVO> stages = new ArrayList<>();
}
