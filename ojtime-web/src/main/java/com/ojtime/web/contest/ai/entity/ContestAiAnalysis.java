package com.ojtime.web.contest.ai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 比赛 AI 分析结果（表 contest_ai_analysis）。
 *
 * <p>同一老师对同一场比赛的同一学生只存一份最新分析（唯一约束 contest_id + user_id + teacher_id）。</p>
 */
@Data
@TableName("contest_ai_analysis")
public class ContestAiAnalysis {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long contestId;

    private Long userId;

    private Long teacherId;

    /** 使用的模型名 */
    private String model;

    /** 整体评分 0-100 */
    private Integer overallScore;

    /** 整体评价 */
    private String overallComment;

    /** 逐题分析（JSONB 数组） */
    private String problemDetails;

    /** 知识点掌握总结 */
    private String knowledgeSummary;

    /** 教学建议 */
    private String teachingAdvice;

    /** 消耗 token 数（估算） */
    private Integer tokensUsed;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
