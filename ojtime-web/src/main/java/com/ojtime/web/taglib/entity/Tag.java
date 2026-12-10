package com.ojtime.web.taglib.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 规范标签（OI 标签库）。表 {@code tag}，4 个维度：knowledge / source / type / year。
 *
 * <p>口径（2026-09-24 站长确认）：旧标签体系整体替换，本题库为唯一标签源；
 * 难度不进本表（继续用 {@code problem.difficulty} 1–10）。题目只挂叶子标签。</p>
 *
 * <p>末尾 6 个字段为「应用层兼容列」：训练模块（知识点树维护 / 软删）沿用，
 * 新库数据不填充（deleted=false、source='library'）。</p>
 */
@Data
@TableName("tag")
public class Tag {

    /** 保留标签库原始 id（稳定不变，非自增）。 */
    @TableId(type = com.baomidou.mybatisplus.annotation.IdType.INPUT)
    private Long id;

    /** 规范名（同 dimension 内唯一）。 */
    private String name;

    /** 维度：knowledge / source / type / year。 */
    private String dimension;

    private Long parentId;

    /** 仅 knowledge 维度有值：1=入门(CSP-J)，2=提高(CSP-S/NOIP)，3=NOI。 */
    private Short level;

    /** 是否叶子（题目只挂叶子）。 */
    private Boolean isLeaf;

    @TableField("sort_order")
    private Integer sortOrder;

    /** 顶层→本节点完整路径（仅供检索）。 */
    private String path;

    // ---- 应用层兼容列 ----
    private String code;
    private String color;
    private String source;
    @TableField("source_tag_id")
    private Long sourceTagId;
    private Boolean deleted;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
