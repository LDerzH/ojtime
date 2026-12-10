package com.ojtime.web.knowledge.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 知识点前置关系（有向边：{@code tag_id} 依赖 {@code prerequisite_tag_id}）。
 *
 * <p>复合主键 (tag_id, prerequisite_tag_id)，不使用 BaseMapper CRUD，读写走
 * {@code KnowledgePrerequisiteMapper} 的自定义 SQL。P1 仅建表 + 提供 CRUD，数据由人工填。</p>
 */
@Data
@TableName("knowledge_prerequisite")
public class KnowledgePrerequisite {

    /** 知识点（后继）。 */
    private Long tagId;

    /** 前置知识点（先修）。 */
    private Long prerequisiteTagId;

    private OffsetDateTime createdAt;
}
