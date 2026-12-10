package com.ojtime.web.myfile.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 管理端用户文件列表行（137 · {@code GET /api/admin/my-files}）。
 *
 * <p>相比 {@link UserFileVO} 多出：上传者用户名/实名、分享数。仍<b>不含 storage_path</b>。</p>
 */
@Data
public class AdminUserFileVO {

    private Long id;

    private String fileName;

    private String ext;

    private String mime;

    private Long sizeBytes;

    private OffsetDateTime createdAt;

    /** 下载地址：/api/admin/my-files/{id}/download */
    private String downloadUrl;

    /** 上传者 user id */
    private Long ownerId;

    /** 上传者用户名 */
    private String ownerName;

    /** 上传者实名（可空） */
    private String ownerRealname;

    /** 该文件的分享条数（含已撤销/已过期） */
    private Integer shareCount;
}
