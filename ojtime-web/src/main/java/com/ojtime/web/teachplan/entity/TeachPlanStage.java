package com.ojtime.web.teachplan.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/** 教学计划的阶段节点（表 teach_plan_stage，155 Slice1）。 */
@Data
@TableName("teach_plan_stage")
public class TeachPlanStage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long planId;

    /** 第几阶段（1,2,3…）。 */
    private Integer seq;

    private String title;

    /** 教学目标（自然语言，喂给 AI + 给老师看）。 */
    private String objective;

    /** 知识点标签 id（JSON 数组文本）。 */
    private String tagIds;

    private Integer difficultyMin;

    private Integer difficultyMax;

    /** 建议课时数。 */
    private Integer lessonCount;

    /** 每课建议题量。 */
    private Integer problemsPerLesson;

    /** 阶段通过判定（JSON 文本，见方案 §4）。 */
    private String passRule;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
