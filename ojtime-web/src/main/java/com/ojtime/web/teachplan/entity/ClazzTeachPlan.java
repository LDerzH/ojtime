package com.ojtime.web.teachplan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 班级挂载教学计划（表 clazz_teach_plan，155 Slice1）。一个班同时只挂一份。 */
@Data
@TableName("clazz_teach_plan")
public class ClazzTeachPlan {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long clazzId;

    private Long teachPlanId;

    /** 当前进行到第几阶段。 */
    private Integer currentStageSeq;

    private OffsetDateTime boundAt;

    private OffsetDateTime updatedAt;
}
