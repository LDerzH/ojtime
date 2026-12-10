package com.ojtime.web.knowledge.dto;

import lombok.Data;

import java.util.List;

/**
 * 数据健康总览（D11 数据质量看板）。
 *
 * <p>所有比率均为 0–1 小数（前端自行乘 100 展示）。</p>
 */
@Data
public class DataQualityOverviewVO {

    /** 在用题总数（deleted=false）。 */
    private long totalActiveProblems;

    // ---- 知识点 ----
    private long knowledgeTagTotal;
    private long knowledgeTagRoots;
    private long knowledgePrerequisiteTotal;
    /** 有 ≥1 知识点的在用题数。 */
    private long knowledgeCovered;
    /** 知识点覆盖率 = knowledgeCovered / totalActiveProblems。 */
    private double knowledgeCoverage;
    /** 无任何知识点的在用题数。 */
    private long knowledgeOrphan;

    // ---- 展示标签（对照） ----
    private long tagCovered;
    private double tagCoverage;

    // ---- 难度 ----
    /** 在用题 difficulty IS NULL 数。 */
    private long difficultyMissing;
    /** 难度缺失率。 */
    private double difficultyMissingRate;
    /** 难度分布（1–10 + null）。 */
    private List<DifficultyCountRow> difficultyDistribution;

    // ---- 题解 / 提示 ----
    /** 有已发布题解（solution.deleted=false）的在用题数。 */
    private long solutionCovered;
    private double solutionCoverage;
    /** problem_hint 表是否存在（P1 尚未建）。 */
    private boolean hintTableExists;
    /** 有提示的在用题数（表不存在时为 null）。 */
    private Long hintCovered;
    /** 提示覆盖率（表不存在时为 null）。 */
    private Double hintCoverage;

    // ---- 门禁 ----
    /** 自动选题是否可用（知识点覆盖率 ≥ 90% 且难度缺失率达标时为 true）。 */
    private boolean autoSelectAvailable;
    /** 逐项门禁明细。 */
    private List<QualityGateVO> gates;
}
