package com.ojtime.web.report.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 举报视图对象（管理列表 / 举报返回）。
 *
 * <p>含「目标摘要」：讨论标题、回复内容片段、目标作者、是否已被软删。
 * 举报接口返回时 {@code duplicated=true} 表示命中已有的重复举报（幂等）。</p>
 */
@Data
public class ReportVO {

    private Long id;

    /** discussion | reply | pm */
    private String targetType;

    private Long targetId;

    /** 被举报内容的作者 id（可空） */
    private Long targetAuthorId;

    /** 被举报内容的作者名（可空） */
    private String targetAuthorName;

    /** 目标摘要：讨论标题 / 回复所属讨论标题 */
    private String targetTitle;

    /** 目标摘要：正文/回复内容片段 */
    private String targetSnippet;

    /** 目标是否已被软删 */
    private Boolean targetDeleted;

    /** 回复举报时，所指讨论帖 id（便于前端跳转） */
    private Long parentDiscussionId;

    private Long reporterId;

    private String reporterName;

    private String reason;

    /** pending | resolved | ignored */
    private String status;

    private OffsetDateTime createdAt;

    private String resolutionReason;

    private OffsetDateTime handledAt;

    private Long handledBy;

    /** 是否命中重复举报（仅举报接口返回时有意义） */
    private Boolean duplicated;
}
