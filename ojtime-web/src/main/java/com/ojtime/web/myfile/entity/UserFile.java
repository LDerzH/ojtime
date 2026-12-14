package com.ojtime.web.myfile.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 用户私人文件（136「我的文件」）。字段与 {@code schema-136-user-file.sql} 保持一致。
 *
 * <p>每条记录归属一个 {@code owner_id}；只有本人与管理员可访问。
 * {@code storage_path} 为相对 {@code ojtime.storage.root} 的路径
 * （如 {@code myfiles/ab/cd/<hash>.<ext>}），<b>永不对外暴露</b>。</p>
 *
 * <p>物理文件按 {@code hash} 去重（同一内容只落盘一份）；逻辑记录按 owner 各存一条
 * （同一 owner 重复上传同内容复用其既有行，见 {@code UserFileService#upload}）。</p>
 */
@Data
@TableName("user_file")
public class UserFile {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 归属用户 id（不可空） */
    private Long ownerId;

    /** 原始文件名（仅存库，绝不参与路径拼接） */
    private String fileName;

    /** 展示用 MIME（下载仍统一 application/octet-stream） */
    private String mime;

    /** 小写扩展名（不含点） */
    private String ext;

    /** 字节数 */
    private Long sizeBytes;

    /** sha256(原始字节)，64 位十六进制小写 */
    private String hash;

    /** 相对 storage.root 的落盘路径（永不外泄） */
    private String storagePath;

    /** 软删标记：true 时不再出现于列表，物理文件与旧记录保留 */
    private Boolean deleted;

    @TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.NEVER)
    private Boolean publicReference;

    @TableField("created_at")
    private OffsetDateTime createdAt;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
