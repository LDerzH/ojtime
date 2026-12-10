package com.ojtime.web.solution.dto;

import lombok.Data;

/**
 * 编辑题解请求体（字段全可选，仅更新非 null 字段）。
 */
@Data
public class SolutionUpdateRequest {

    private String title;

    private String content;

    /** 更换关联题目（可选，必须为已存在的题目） */
    private Long problemId;
}
