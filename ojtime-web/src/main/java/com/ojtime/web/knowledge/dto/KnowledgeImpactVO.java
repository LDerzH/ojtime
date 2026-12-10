package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 知识点树「迁移影响 / 覆盖率」快照（管理员查看）。
 */
@Data
public class KnowledgeImpactVO {

    /** 存量展示标签 problem_tag 数（对照）。 */
    private long tagTotal;
    /** 知识点总节点数。 */
    private long knowledgeTagTotal;
    /** 根节点数。 */
    private long knowledgeRoots;
    /** 子节点数。 */
    private long knowledgeChildren;
    /** 人工新增（非迁移）节点数。 */
    private long knowledgeManual;
    /** problem_knowledge_ref 关联行数。 */
    private long refTotal;
    /** 在用题总数。 */
    private long activeProblems;
    /** 有知识点的在用题数。 */
    private long coveredProblems;
    /** 覆盖率。 */
    private double coverage;
    /** 无知识点的在用题数。 */
    private long orphanProblems;
}
