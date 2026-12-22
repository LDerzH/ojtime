package com.ojtime.web.discussion.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 回复视图对象。
 */
@Data
public class DiscussionReplyVO {

    private Long id;

    private String content;

    private Long authorId;

    /** 作者名（users.username） */
    private String authorName;

    /** 被回复的回复 id，可空（平铺回复为 null） */
    private Long parentId;

    /** 被回复者显示名（parentId 指向的回复作者）；父回复已删/不存在时为 null */
    private String parentAuthorName;
    private Long parentAuthorId;

    /** 被回复内容摘要（截断，压平空白）；父回复已删/不存在时为 null */
    private String parentExcerpt;

    /**
     * 直接父回复（parentId 指向的这条）已被删除/驳回。
     * 前端据此在引用处显示「原回复已删除」。
     */
    private Boolean parentDeleted;

    /**
     * 父链上（直接父与直接父之间）被软删的层数。
     * 前端据此在该楼内保留「此楼已删除」占位，保证子回复不丢。
     */
    private Integer parentChainHidden;

    /** 父链数据异常（父指向其他帖子/记录不存在），前端按顶级展示。 */
    private Boolean parentBroken;

    private OffsetDateTime createdAt;

    /** 审核状态：approved / pending / rejected（前端据此显示「审核中」标记） */
    private String reviewStatus;

    /** 刚发布的内容是否进入审核（仅 create 接口返回时置位，供前端弹提示） */
    private Boolean pendingReview;
}
