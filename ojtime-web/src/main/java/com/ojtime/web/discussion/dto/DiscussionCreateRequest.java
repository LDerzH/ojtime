package com.ojtime.web.discussion.dto;

import lombok.Data;

/**
 * 发帖请求体。
 */
@Data
public class DiscussionCreateRequest {

    /** 标题，必填（≤255 字符） */
    private String title;

    /** 正文（markdown），必填 */
    private String content;

    /** 分类，缺省 chat；取值 notice/bug/help/algo/review/share/chat */
    private String category;

    /** 关联题目内部 id，可空。分类为 help 时可选，其余不绑 */
    private Long problemId;

    /** 关联比赛内部 id，可空。分类为 review 时必填 */
    private Long contestId;
}
