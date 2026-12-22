package com.ojtime.web.solution.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题解列表项（不含正文）。
 */
@Data
public class SolutionListItemVO {

    private Long id;

    private String title;

    /** 关联题目内部 id */
    private Long problemId;

    /** 关联题目展示编号（problem.pid） */
    private String problemPid;

    /** 关联题目标题 */
    private String problemTitle;

    /** 关联题目难度 */
    private Integer problemDifficulty;

    private Long authorId;

    /** 作者名（users.username） */
    private String authorName;

    private Integer views;

    private OffsetDateTime createdAt;

    /** 审核状态：pending / approved / rejected（作者/审核者可见） */
    private String status;

    private String reviewReason;

    private Integer reviewRound;
    private String reviewVersion;

    private OffsetDateTime reviewedAt;

    /** 点赞数 */
    private Long likeCount = 0L;

    /** 当前用户是否已赞 */
    private Boolean likedByMe = false;
}
