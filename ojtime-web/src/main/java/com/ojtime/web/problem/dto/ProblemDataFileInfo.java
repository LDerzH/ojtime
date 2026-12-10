package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 测试数据文件元信息（文件列表用，不含内容）。
 *
 * <p>大文件（> 512KB）不计算行数（{@code lines=null}），避免每次列目录都读大文件。</p>
 */
@Data
public class ProblemDataFileInfo {

    /** 文件名，如 1.in / 1.out */
    private String name;

    /** 文件字节数 */
    private long size;

    /** 行数（文件不超过 512KB 时给出，否则为 null） */
    private Integer lines;
}
