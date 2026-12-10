package com.ojtime.web.knowledge.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 题目 ↔ 知识点关联。「整体替换」后统一使用规范链接表 {@code problem_tag(problem_id, tag_id)}；
 * 知识点即 {@code tag} 表中 {@code dimension='knowledge'} 的行。
 *
 * <p>复合主键 (problem_id, tag_id)，读写走 {@code ProblemKnowledgeRefMapper} 自定义 SQL。</p>
 */
@Data
@TableName("problem_tag")
public class ProblemKnowledgeRef {

    private Long problemId;

    @TableField("tag_id")
    private Long knowledgeTagId;

    private OffsetDateTime createdAt;
}
