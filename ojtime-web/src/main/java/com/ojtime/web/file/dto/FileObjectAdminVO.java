package com.ojtime.web.file.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 管理端文件列表项（135，{@code GET /api/admin/files}）。
 *
 * <p><b>不暴露</b> {@code storage_path}（落盘物理路径）。</p>
 */
@Data
public class FileObjectAdminVO {

    private Long id;

    private Long ownerId;

    private String hash;

    private String mime;

    private String ext;

    private Long sizeBytes;

    private Integer width;

    private Integer height;

    /** 用途标签 */
    private String scope;

    /** 参考引用次数（软统计） */
    private Integer refCount;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    /** 访问地址 */
    private String url;
}
