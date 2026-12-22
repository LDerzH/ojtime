package com.ojtime.web.myfile.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 公开分享信息（136，{@code GET /api/s/{token}/info}）。
 *
 * <p><b>不暴露 file_id / storage_path</b>；只给展示所需。</p>
 */
@Data
public class SharePublicInfoVO {

    /** 文件名（展示用） */
    private String fileName;

    /** 字节数 */
    private Long sizeBytes;

    /** 扩展名 */
    private String ext;

    /** 上传者用户名（不含真名，避免泄露） */
    private String uploaderName;
    private Long uploaderId;

    /** 文件上传时间 */
    private OffsetDateTime uploadedAt;

    /** 分享过期时间（null = 永久） */
    private OffsetDateTime expireAt;
}
