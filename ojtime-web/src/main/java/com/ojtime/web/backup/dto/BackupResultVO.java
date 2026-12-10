package com.ojtime.web.backup.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 一键备份结果（阶段100·备份 / 恢复可视化）。
 */
@Data
public class BackupResultVO {

    /** 生成的备份文件名。 */
    private String name;

    /** 字节大小。 */
    private long size;

    /** 人类可读大小。 */
    private String sizeText;

    /** 备份完成时间。 */
    private OffsetDateTime createdAt;
}
