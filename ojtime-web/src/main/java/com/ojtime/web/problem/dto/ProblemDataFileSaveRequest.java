package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 单个测试数据文件写入请求体。
 *
 * <p>用于 PUT（仅修改已存在文件）与 POST（新增测试点）。新增非交互题的 `.in` 时，
 * 若配对文件 `.out` 尚不存在，必须在 {@code counterpartContent} 中同时给出其内容，
 * 保证 in/out 成对存在。</p>
 */
@Data
public class ProblemDataFileSaveRequest {

    /** 文件名，仅允许 {@code N.in} / {@code N.out} / {@code N.ans} */
    private String name;

    /** 文件内容（UTF-8 文本） */
    private String content;

    /** 新增测试点时配对文件的内容（可选；仅在配对文件缺失时必须提供） */
    private String counterpartContent;
}
