package com.ojtime.web.solution.dto;

import lombok.Data;

/**
 * 发布题解请求体。
 */
@Data
public class SolutionCreateRequest {

    /** 关联题目内部 id，必填（problem.id） */
    private Long problemId;

    /** 标题，必填（≤255 字符） */
    private String title;

    /** 正文（markdown），必填 */
    private String content;
}
