package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 阶段推进 / 生成下一阶段训练 结果（156 Slice2）。 */
@Data
public class StageAdvanceResultVO {
    private Long clazzId;
    /** 本次推进的阶段 seq。 */
    private Integer advancedSeq;
    /** 推进后班级当前阶段 seq。 */
    private Integer currentStageSeq;
    private OffsetDateTime passedAt;
    /** 若本次同时生成了下一阶段训练，其 plan id。 */
    private Long nextTrainPlanId;
    private String nextTrainPlanTitle;
    private Boolean nextGenerated;
    /** 本次 generate-next 生成的阶段 seq（独立接口返回）。 */
    private Integer generatedStageSeq;
    private String message;
}
