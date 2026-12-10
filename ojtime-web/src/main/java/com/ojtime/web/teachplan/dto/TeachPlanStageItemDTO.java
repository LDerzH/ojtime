package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 教学计划阶段（前端整表提交的单条，155 Slice1）。 */
@Data
public class TeachPlanStageItemDTO {
    /** 已有阶段 id（新增为空）。 */
    private Long id;
    /** 顺序（1 起；缺省按数组下标顺序）。 */
    private Integer seq;
    private String title;
    private String objective;
    private java.util.List<Long> tagIds;
    private Integer difficultyMin;
    private Integer difficultyMax;
    private Integer lessonCount;
    private Integer problemsPerLesson;
    private String passRule;
}
