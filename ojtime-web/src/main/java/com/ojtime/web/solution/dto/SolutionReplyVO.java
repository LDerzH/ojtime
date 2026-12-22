package com.ojtime.web.solution.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题解回复视图对象。
 */
@Data
public class SolutionReplyVO {

    private Long id;

    private String content;

    private Long authorId;

    /** 作者展示名（统一实名可见性规则：教师/管理员真名，学生看他人回退用户名） */
    private String authorName;

    /** 被回复的回复 id，可空（平铺回复为 null） */
    private Long parentId;

    /** 被回复者展示名（parentId 指向的回复作者）；父回复已删/不存在时为 null */
    private String parentAuthorName;
    private Long parentAuthorId;

    /** 被回复内容摘要（截断，压平空白）；父回复已删/不存在时为 null */
    private String parentExcerpt;

    private OffsetDateTime createdAt;
}
