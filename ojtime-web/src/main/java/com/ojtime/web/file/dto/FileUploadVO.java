package com.ojtime.web.file.dto;

import lombok.Data;

/**
 * 文件上传返回体（135）。{@code url} 即 {@code /api/files/{id}}，可直接贴进 Markdown。
 */
@Data
public class FileUploadVO {

    /** 文件 id */
    private Long id;

    /** 访问地址（相对站点根）：/api/files/{id} */
    private String url;

    /** 实际 MIME（重编码后） */
    private String mime;

    /** 字节数（重编码后） */
    private Long size;

    /** 宽（可空） */
    private Integer width;

    /** 高（可空） */
    private Integer height;

    /** 是否命中已有文件（true = 未新落盘，复用既有记录） */
    private Boolean deduped;
}
