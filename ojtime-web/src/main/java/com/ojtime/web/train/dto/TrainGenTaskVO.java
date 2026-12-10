package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/** AI 生成任务状态（前端轮询）。 */
@Data
public class TrainGenTaskVO {
    private Long taskId;
    private Long planId;
    /** student（学生个人方案生成）时的学生 id。 */
    private Long studentId;
    /** plan | student。 */
    private String kind;
    /** running | done | failed */
    private String status;
    /** done 时的结果模式：ai | rule | ai_failed。 */
    private String resultMode;
    private List<String> suggestions;
    private String error;
    /** 计划标题（便于前端展示）。 */
    private String planTitle;
    /** 任务参数（JSON；next_stage 等类型含预览数据）。 */
    private String params;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
