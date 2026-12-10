package com.ojtime.web.file.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 文件对象（135 通用文件 / 图床）。字段与 {@code schema-135-file.sql} 保持一致。
 *
 * <p>去重键 = {@code sha256}（唯一索引 {@code WHERE deleted = false}）。同一份内容只落盘一份，
 * {@code owner_id} 记首次上传者（简化口径，一期不做引用表）。</p>
 *
 * <p>{@code storage_path} 为相对 {@code ojtime.storage.root} 的路径（如
 * {@code upload/ab/cd/<hash>.png}），<b>永不对外暴露</b>。</p>
 */
@Data
@TableName("file_object")
public class FileObject {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 上传者（首次上传者）user id；可空（系统/预置资源） */
    private Long ownerId;

    /** sha256(重编码后字节)，64 位十六进制小写 */
    private String hash;

    /** 实际 MIME（由落盘格式决定，不信任上传方声明） */
    private String mime;

    /** 实际扩展名：png/jpg/gif/webp */
    private String ext;

    /** 字节数 */
    private Long sizeBytes;

    /** 宽（能解析则填） */
    private Integer width;

    /** 高（能解析则填） */
    private Integer height;

    /** 相对 storage.root 的落盘路径（永不外泄） */
    private String storagePath;

    /** 用途标签：common / avatar / banner … */
    private String scope;

    /** 被引用次数（软统计，一期不做 GC） */
    private Integer refCount;

    /** 软删标记：true 时旧 URL 仍可读，仅从列表/去重中排除 */
    private Boolean deleted;

    @TableField("created_at")
    private OffsetDateTime createdAt;
}
