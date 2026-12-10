package com.ojtime.web.discussion.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 讨论详情视图对象（帖子 + 回复列表）。
 */
@Data
public class DiscussionDetailVO {

    private Long id;

    private String title;

    private String content;

    private String category;

    private Long problemId;

    /** 关联题目展示编号（problem.pid） */
    private String problemPid;

    /** 关联题目标题 */
    private String problemTitle;

    /** 关联比赛内部 id，可空 */
    private Long contestId;

    /** 关联比赛标题 */
    private String contestTitle;

    private Long authorId;

    private String authorName;

    private Boolean pinned;

    private Boolean featured;

    private Boolean locked;

    private Integer views;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    private List<DiscussionReplyVO> replies = new ArrayList<>();

    /** 回复分页：总回复数（根回复数） */
    private Long total;

    /** 当前页码（1-based） */
    private Long page;

    /** 每页条数（根回复数） */
    private Long size;

    /** 点赞数 */
    private Long likeCount = 0L;

    /** 当前用户是否已赞 */
    private Boolean likedByMe = false;
}
