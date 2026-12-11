package com.ojtime.web.solution.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 题解详情视图对象（正文 + 关联题目 + 作者）。
 */
@Data
public class SolutionDetailVO {

    private Long id;

    private String title;

    /** 正文（markdown） */
    private String content;

    /** 关联题目内部 id */
    private Long problemId;

    /** 关联题目展示编号（problem.pid） */
    private String problemPid;

    /** 关联题目标题 */
    private String problemTitle;

    /** 关联题目难度 */
    private Integer problemDifficulty;

    private Long authorId;

    private String authorName;

    private Integer views;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 审核状态：pending / approved / rejected */
    private String status;

    /** 驳回理由（作者/审核者可见） */
    private String reviewReason;

    private Integer reviewRound;

    /** 审核时间 */
    private OffsetDateTime reviewedAt;

    /** 审核人 users.id */
    private Long reviewedBy;

    /** 回复列表（含楼中楼，按创建时间升序） */
    private List<SolutionReplyVO> replies = new ArrayList<>();

    /** 点赞数 */
    private Long likeCount = 0L;

    /** 当前用户是否已赞 */
    private Boolean likedByMe = false;
}
