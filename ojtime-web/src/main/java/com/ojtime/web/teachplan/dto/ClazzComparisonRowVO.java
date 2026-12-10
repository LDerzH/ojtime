package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 多班对比 · 单个班级一行（157 Slice3）。 */
@Data
public class ClazzComparisonRowVO {
    private Long clazzId;
    private String clazzName;
    private String ownerName;
    private Integer totalStudents;
    /** 当前进行到第几阶段。 */
    private Integer currentStageSeq;
    /** 已通过的阶段数（teach_stage_progress.status=passed）。 */
    private Integer passedStageCount;
    /** 整体进度百分比 = 已通过阶段数 / 总阶段数 * 100。 */
    private Integer progressPercent;
    /** 首次挂载时间（用于判断推进速度）。 */
    private OffsetDateTime boundAt;
    /** 与 teach_plan.stages 一一对应的阶段状态。 */
    private List<ClazzPlanComparisonStageVO> statuses = new ArrayList<>();
}
