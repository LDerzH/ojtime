package com.ojtime.web.knowledge.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 知识点树节点（训练模块）。「整体替换」后**直接映射规范标签库表 {@code tag}**
 * （仅取 {@code dimension='knowledge'} 的行），不再有独立的 {@code knowledge_tag} 表。
 *
 * <p>口径（2026-09-24）：旧 {@code knowledge_tag} 已备份为
 * {@code knowledge_tag_bak_tagswap_20260924} 且不再被引用；知识点树 = 新库 knowledge 维度（239 条）。</p>
 *
 * <p>注意：所有查询都必须带 {@code dimension='knowledge'} 过滤，避免读到 source/type/year 维度。</p>
 */
@Data
@TableName("tag")
public class KnowledgeTag {

    @TableId(type = IdType.INPUT)
    private Long id;

    /** 知识点名（树节点显示名）。 */
    private String name;

    /** 维度（本实体恒为 knowledge；由服务层写入过滤）。 */
    private String dimension;

    /** 根节点稳定标识（新库无 code，恒为 null；保留字段兼容旧代码/前端）。 */
    private String code;

    /** 展示色（新库无 color，恒为 null；前端按维度着色）。 */
    private String color;

    /** 父节点 id；null = 根节点。 */
    private Long parentId;

    /** 是否叶子（题目只挂叶子）。 */
    private Boolean isLeaf;

    /** 层级（仅 knowledge：1/2/3）。 */
    private Short level;

    /** 同层排序（越小越靠前）。映射到新库列 sort_order。 */
    @TableField("sort_order")
    private Integer sort;

    /** 顶层→本节点完整路径（仅供检索）。 */
    private String path;

    /** 来源：library（标签库导入）/ manual（人工新建）。 */
    private String source;

    /** 迁移来源（保留字段，新库恒为 null）。 */
    private Long sourceTagId;

    private Boolean deleted;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
