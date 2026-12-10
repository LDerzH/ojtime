package com.ojtime.web.contest.dto;

import lombok.Data;

/**
 * 比赛/作业详情里的单个题目 VO。
 */
@Data
public class ContestProblemVO {

    private Long problemId;

    private String pid;

    private String title;

    /** 该题在本比赛中的分值 */
    private Integer score;

    private Integer displayOrder;

    /** 题面 markdown（仅对有权查看者返回，否则 null） */
    private String content;

    /** 是否已对当前用户公开题面 */
    private Boolean contentVisible;
}
