package com.ojtime.web.train.dto;

import lombok.Data;

/**
 * 生成下一阶段训练的请求（学情分析 + 下一阶段教学计划）。
 */
@Data
public class TrainNextStageRequest {

    /** 选题模式：ai | rule | auto */
    private String mode;

    /** 追加课次数（默认取下一阶段建议课时数） */
    private Integer lessonCount;

    /** 每课建议题量（默认取下一阶段配置） */
    private Integer problemsPerLesson;

    /** true=异步（返回 taskId，前端轮询） */
    private Boolean async;

    /** 班级基础变更：是否让已单独调整的学生跟随 */
    private Boolean applyToOverridden;
}
