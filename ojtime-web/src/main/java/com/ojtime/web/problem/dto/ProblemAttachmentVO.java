package com.ojtime.web.problem.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题目附件展示对象（下发前端）。
 *
 * <p>{@code downloadUrl} 为可直接访问的下载地址（公开题面可读 → 游客亦可下载）；不暴露 storage_path。</p>
 */
@Data
public class ProblemAttachmentVO {

    private Long id;

    private Long problemId;

    /** 展示 / 下载文件名 */
    private String filename;

    private String ext;

    private String mime;

    private Long sizeBytes;

    private Integer sort;

    /** 下载地址（形如 {@code /api/problems/{id}/attachments/{aid}/download}） */
    private String downloadUrl;

    private OffsetDateTime createdAt;
}
