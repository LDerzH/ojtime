package com.ojtime.web.discussion.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 讨论列表项（不含正文）。
 */
@Data
public class DiscussionListItemVO {

    private Long id;

    private String title;

    private String category;

    private Long problemId;

    /** 关联题目展示编号（problem.pid），未关联或题目已删时为空 */
    private String problemPid;

    /** 关联题目标题，未关联或题目已删时为空 */
    private String problemTitle;

    /** 关联比赛内部 id，可空 */
    private Long contestId;

    /** 关联比赛标题，未关联或比赛已删时为空 */
    private String contestTitle;

    private Long authorId;

    /** 作者名（users.username） */
    private String authorName;

    /** 回复数（未软删） */
    private long replyCount;

    private Boolean pinned;

    private Boolean featured;

    private Boolean locked;

    private Integer views;

    private OffsetDateTime createdAt;

    /** 最后回复时间（无回复为空） */
    private OffsetDateTime lastReplyAt;

    /** 点赞数 */
    private Long likeCount = 0L;

    /** 当前用户是否已赞 */
    private Boolean likedByMe = false;
}
