package com.ojtime.web.myfile.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 「我的文件」分享链接（136 · 方案 B：随机 token 链接）。
 *
 * <p>一条记录 = 一个分享链接（token）。同一文件可有多条（各自独立有效期）。
 * 外部只见 {@code token}，<b>不暴露 file_id / storage_path</b>。</p>
 */
@Data
@TableName("user_file_share")
public class UserFileShare {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联文件 id（内部使用，不外泄） */
    private Long fileId;

    /** 文件所有者 id（撤销鉴权用） */
    private Long ownerId;

    /** 不可猜的随机 token（32 位 hex = 128 bit 熵），唯一 */
    private String token;

    /** 过期时间（null = 永久） */
    @TableField("expire_at")
    private OffsetDateTime expireAt;

    /** 累计下载次数 */
    @TableField("download_count")
    private Long downloadCount;

    /** 最近一次下载时间 */
    @TableField("last_download_at")
    private OffsetDateTime lastDownloadAt;

    /** 是否已撤销 */
    private Boolean revoked;

    @TableField("created_at")
    private OffsetDateTime createdAt;
}
