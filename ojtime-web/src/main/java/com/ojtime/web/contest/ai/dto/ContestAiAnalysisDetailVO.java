package com.ojtime.web.contest.ai.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 单个学生的完整 AI 分析报告（详情）。
 */
@Data
public class ContestAiAnalysisDetailVO {

    private Long contestId;

    private Long userId;

    private String username;

    private String realname;

    private String clazzName;

    /** 榜单排名 */
    private Integer rank;

    /** 整体评分 0-100 */
    private Integer overallScore;

    /** 整体评价 */
    private String overallComment;

    /** 逐题分析 */
    private List<ProblemAnalysisDetailVO> problemDetails;

    /** 知识点掌握总结 */
    private String knowledgeSummary;

    /** 教学建议 */
    private String teachingAdvice;

    /** 消耗 token 数 */
    private Integer tokensUsed;

    /** 使用的模型名 */
    private String model;

    /** 分析生成时间 */
    private OffsetDateTime createdAt;

    /** 更新时间 */
    private OffsetDateTime updatedAt;
}
