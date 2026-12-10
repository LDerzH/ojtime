package com.ojtime.web.teachplan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 某班某阶段的完成情况（表 teach_stage_progress，155 Slice1 建表 / Slice2 推进用）。 */
@Data
@TableName("teach_stage_progress")
public class TeachStageProgress {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long clazzId;

    private Long teachPlanId;

    private Integer stageSeq;

    /** 该阶段对应的训练 plan id（可空）。 */
    private Long trainPlanId;

    /** pending | running | passed */
    private String status;

    private OffsetDateTime passedAt;

    /** 老师确认推进的人。 */
    private Long confirmedBy;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
