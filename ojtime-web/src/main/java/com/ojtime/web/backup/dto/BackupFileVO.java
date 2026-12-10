package com.ojtime.web.backup.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 备份文件元信息（阶段100「便于网站管理」· 备份 / 恢复可视化）。
 *
 * <p>数据库备份为 {@code .dump} 文件；文件备份为 {@code files-YYYYMMDD-HHmmss}
 * （精简）或 {@code files-full-YYYYMMDD-HHmmss}（完整）<b>快照目录</b>。
 * {@code name} 恒满足白名单正则（见 {@code BackupService}），前端可直接用于下载 / 删除 / 恢复。</p>
 */
@Data
public class BackupFileVO {

    /** 名称（如 {@code ojtime-20260930-031500.dump} 或 {@code files-20260930-031500}）。 */
    private String name;

    /** 字节大小（文件备份为快照目录实际占用）。 */
    private long size;

    /** 人类可读大小（如 {@code 1.2 MB}）。 */
    private String sizeText;

    /** 文件修改时间（= 备份完成时间）。 */
    private OffsetDateTime modifiedAt;
}
