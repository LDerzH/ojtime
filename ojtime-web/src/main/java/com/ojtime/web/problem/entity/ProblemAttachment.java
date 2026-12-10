package com.ojtime.web.problem.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题目附件（每题可挂多个任意类型附件，供下载）。
 *
 * <p>字段与 {@code schema-problem-attachment.sql} 保持一致。物理文件独立存放于
 * {@code <storage.root>/attachments/} 下（按内容 hash 分片命名），
 * {@code storage_path} 为相对 {@code ojtime.storage.root} 的路径，<b>永不对外暴露</b>。</p>
 *
 * <p>本表 <b>不依赖</b> {@code file_object}（135 图床）——图床会强制重编码且仅收图片，
 * 无法承载 zip/pdf/doc 等任意类型；此处直接保存 storage_path / mime / size，自包含。</p>
 */
@Data
@TableName("problem_attachment")
public class ProblemAttachment {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 归属题目 id（problem.id，非展示编号 pid） */
    private Long problemId;

    /** 对外展示名 + 下载名（原始文件名，仅存库不参与路径拼接） */
    private String filename;

    /** 小写扩展名（不含点） */
    private String ext;

    /** 展示用 MIME（下载统一 application/octet-stream） */
    private String mime;

    /** 字节数 */
    private Long sizeBytes;

    /** sha256(原始字节)，64 位十六进制小写（物理文件去重名） */
    private String hash;

    /** 相对 storage.root 的落盘路径（永不外泄） */
    private String storagePath;

    /** 同题内展示排序（升序；新增取当前数量） */
    private Integer sort;

    /** 上传者用户 id */
    private Long uploaderId;

    @TableField("created_at")
    private OffsetDateTime createdAt;
}
