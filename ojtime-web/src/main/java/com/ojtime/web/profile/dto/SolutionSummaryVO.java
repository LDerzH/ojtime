package com.ojtime.web.profile.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 个人主页「TA 的题解」摘要（147）。
 *
 * <p>用于 {@link UserProfileVO#getRecentSolutions()}：只含列表展示所需最小字段，不含正文。</p>
 */
@Data
public class SolutionSummaryVO {

    private Long id;

    private String title;

    /** 关联题目展示编号（problem.pid）；题目软删或缺失时为 null */
    private String problemPid;

    /** 关联题目标题；题目软删或缺失时为 null */
    private String problemTitle;

    /** 浏览量（solution.views） */
    private Integer viewCount;

    private OffsetDateTime createdAt;
}
