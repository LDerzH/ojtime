package com.ojtime.web.contest.ai.dto;

import lombok.Data;

/**
 * 单题分析详情（problem_details JSON 数组中每一项的 Java 表示）。
 */
@Data
public class ProblemAnalysisDetailVO {

    /** 题号（如 T1001） */
    private String pid;

    /** 题目标题 */
    private String title;

    /** 该题得分 */
    private Integer score;

    /** 该题满分 */
    private Integer fullScore;

    /** 生成时的有效赛内提交次数，旧报告没有此字段。 */
    private Integer submissionCount;

    /** 生成时是否通过或满分。 */
    private Boolean completed;

    /** 代码风格评价 */
    private String codeStyle;

    /** 使用的算法/思路 */
    private String algorithmUsed;

    /** 错误分析 */
    private String errorAnalysis;

    /** 改进建议 */
    private String improvement;
}
