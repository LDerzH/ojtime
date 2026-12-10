package com.ojtime.web.myfile.dto;

import lombok.Data;

/**
 * 「我的文件」上传返回（136）。
 */
@Data
public class UserFileUploadVO {

    /** 文件 id */
    private Long id;

    /** 原始文件名（清洗后） */
    private String fileName;

    /** 扩展名 */
    private String ext;

    /** 字节数 */
    private Long sizeBytes;

    /** 是否命中当前用户既有同内容文件（true = 未新增行 / 未重复计配额） */
    private Boolean deduped;

    /** 上传后该用户已用字节 */
    private Long quotaUsedBytes;

    /** 配额字节（0 = 不限） */
    private Long quotaBytes;
}
