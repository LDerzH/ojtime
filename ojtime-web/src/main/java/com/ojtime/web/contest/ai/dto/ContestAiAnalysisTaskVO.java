package com.ojtime.web.contest.ai.dto;

import lombok.Data;

/** 后台生成学生 AI 学情分析任务状态。 */
@Data
public class ContestAiAnalysisTaskVO {

    private String taskId;
    /** running | completed */
    private String status;
    private int total;
    private int completed;
    private int succeeded;
    private int failed;
    private String message;
}
