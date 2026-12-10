package com.ojtime.web.train.dto;

import lombok.Data;

/** 建训练计划草稿。 */
@Data
public class TrainPlanCreateRequest {
    private String title;
    /** class | student */
    private String scope;
    private Long clazzId;
    private Long studentId;
    private TrainDirectionDTO direction;
    /** ai | rule | auto（auto=有 AI 用 AI，否则规则） */
    private String mode;
    private Integer lessonCount;
    private Integer problemsPerLesson;
    /** 155（可选）：训练来源，free | teach_plan；不传=自由模式（行为不变）。 */
    private String source;
    /** 155（可选）：来源于哪个 teach_plan_stage；传了即按教学计划建训练。 */
    private Long stageId;

    /** true 时走异步生成（立即返回 taskId，前端轮询）。 */
    private Boolean async;
}
