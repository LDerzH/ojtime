package com.ojtime.web.discussion.dto;

import lombok.Data;

/**
 * 编辑帖子请求体（字段全可选，仅更新非 null 字段）。
 */
@Data
public class DiscussionUpdateRequest {

    private String title;

    private String content;

    private String category;

    /** 关联题目内部 id；传 0 表示解除关联 */
    private Long problemId;

    /** 关联比赛内部 id；传 0 表示解除关联 */
    private Long contestId;
}
