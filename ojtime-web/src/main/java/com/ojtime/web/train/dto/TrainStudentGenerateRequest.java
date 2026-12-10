package com.ojtime.web.train.dto;

import lombok.Data;

/** 班级面板：为某学生单独生成方案（不改动班级基础；P4）。 */
@Data
public class TrainStudentGenerateRequest {
    /** ai | rule | auto；空=沿用该生/班级方向推导。 */
    private String mode;
    /** 该生方向覆盖（可含 intent）。 */
    private TrainDirectionDTO direction;
    private Integer lessonCount;
    private Integer problemsPerLesson;
    /** true 时走异步生成（立即返回 taskId，前端轮询）。 */
    private Boolean async;
}
