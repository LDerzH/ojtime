package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 单个测试数据文件内容 VO（在线预览/编辑用）。
 *
 * <p>大文件保护：文件超过 {@code MAX_PREVIEW_BYTES}（512KB）时只返回前 512KB，
 * {@code truncated=true} 且 {@code size} 为原始字节数；前端据此禁用「保存」，
 * 避免把被截断的内容写回覆盖原文件。</p>
 */
@Data
public class ProblemDataFileVO {

    /** 文件名，如 1.in / 1.out / 1.ans */
    private String name;

    /** 文本内容（UTF-8；非法字节按 U+FFFD 替换） */
    private String content;

    /** 文件原始字节数 */
    private long size;

    /** 是否被截断（size > 512KB 时为 true） */
    private boolean truncated;

    /** 行数（内容未截断时给出，否则为 null） */
    private Integer lines;
}
