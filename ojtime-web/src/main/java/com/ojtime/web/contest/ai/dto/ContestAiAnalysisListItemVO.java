package com.ojtime.web.contest.ai.dto;

import com.ojtime.web.contest.dto.RankingVO;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * AI 分析列表项（用于列表展示，含学生基本信息 + 整体评分）。
 */
@Data
public class ContestAiAnalysisListItemVO {

    private Long userId;

    private String username;

    private String realname;

    private String clazzName;

    private List<RankingVO.ClassOption> classes;

    private List<Long> attemptedProblemIds;

    private List<Long> completedProblemIds;

    private Integer problemCount;

    /** 榜单排名 */
    private Integer rank;

    /** 总得分（分数制）/ 解题数（ACM 制） */
    private Integer totalScore;

    /** 得分率（0-100，方便前端展示） */
    private Double scoreRate;

    /** 是否已有分析结果 */
    private boolean analyzed;

    /** 整体评分 0-100（有分析结果时填充） */
    private Integer overallScore;

    /** 整体评价摘要（截取前 100 字左右） */
    private String overallComment;

    /** 用的模型名 */
    private String model;

    /** 分析生成时间 */
    private OffsetDateTime createdAt;
}
