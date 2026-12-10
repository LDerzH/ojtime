package com.ojtime.web.train.dto;

import lombok.Data;

/** 重新生成 / 追加节点。 */
@Data
public class TrainGenerateRequest {
    /** ai | rule | auto；空=沿用计划上次模式。 */
    private String mode;
    /** true=追加（从最大 seq 继续），false/空=整体重生成。 */
    private Boolean append;
    private Integer lessonCount;
    private Integer problemsPerLesson;
    /** P4：可选，覆盖方向（含 intent 意向驱动）；空=沿用计划已存方向。 */
    private TrainDirectionDTO direction;
    /** P4 口径修正：班级基础变更时是否让「已单独调整」的学生跟随（true=清除其覆盖改为跟随）；默认/空=false 保持不跟随。 */
    private Boolean applyToOverridden;
    /** true 时走异步生成（立即返回 taskId，前端轮询）。 */
    private Boolean async;
}
