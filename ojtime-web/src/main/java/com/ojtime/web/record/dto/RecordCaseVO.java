package com.ojtime.web.record.dto;

import lombok.Data;

/**
 * 单测试点结果 VO。
 */
@Data
public class RecordCaseVO {

    private Integer caseIdx;

    private String status;

    private Integer score;

    /** 该测试点满分（按题目总分分配或显式设置）；0 表示未提供（如客观题） */
    private Integer maxScore;

    private Integer timeMs;

    private Integer memoryKb;

    private String message;

    /** 该测试点所属子任务 id（阶段66，未分组为 null） */
    private String subtaskId;
}
