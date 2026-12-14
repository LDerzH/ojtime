package com.ojtime.web.myfile.dto;

import lombok.Data;

/**
 * 「我的文件」列表行（136）。<b>不含 storage_path</b>（绝不外泄落盘路径）。
 */
@Data
public class UserFileVO {

    /** 文件 id */
    private Long id;

    private boolean publicReference;

    /** 原始文件名（展示用） */
    private String fileName;

    /** 小写扩展名 */
    private String ext;

    /** 展示用 MIME */
    private String mime;

    /** 字节数 */
    private Long sizeBytes;

    /** 上传时间 */
    private java.time.OffsetDateTime createdAt;

    /** 下载地址（相对站点根）：/api/my-files/{id}/download */
    private String downloadUrl;
}
