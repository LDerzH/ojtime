package com.ojtime.web.sensitive.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 敏感词改动留档（阶段「敏感词过滤 + 自动禁言」追加；导入/导出/CRUD 留痕）。
 *
 * <p>字段与 {@code schema-sensitive-word.sql} 的 {@code sensitive_word_log} 表一致。</p>
 */
@Data
@TableName("sensitive_word_log")
public class SensitiveWordLog {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** create / update / delete / import */
    private String action;

    /** 涉及词条（删除 / 新增主词；import 为 null 或摘要） */
    private String word;

    /** 级别（可空） */
    private Integer level;

    /** 改前摘要（JSON 文本，可空） */
    private String beforeValue;

    /** 改后摘要（JSON 文本，可空） */
    private String afterValue;

    /** 备注（导入摘要等） */
    private String remark;

    /** 操作人 users.id（可空） */
    private Long operatorId;

    /** 操作人用户名（冗余） */
    private String operatorName;

    private OffsetDateTime createdAt;
}
