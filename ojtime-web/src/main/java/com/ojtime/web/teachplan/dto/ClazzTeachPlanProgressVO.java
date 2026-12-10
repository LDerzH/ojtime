package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 班级教学计划进度总览（156 Slice2）：GET /api/clazz/{clazzId}/teach-plan/progress。 */
@Data
public class ClazzTeachPlanProgressVO {
    private Long clazzId;
    private String clazzName;
    /** 是否已挂载教学计划。 */
    private Boolean bound;
    private Long teachPlanId;
    private String teachPlanTitle;
    private String teachPlanTerm;
    /** 当前进行到第几阶段。 */
    private Integer currentStageSeq;
    private Integer stageCount;
    /** 班级学生数（不含教师/管理员）。 */
    private Integer totalStudents;
    private List<StageProgressVO> stages = new ArrayList<>();
}
