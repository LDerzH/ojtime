package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 标签导入结果 / 预览（dryRun 与落库同一结构，便于对比一致性）。
 */
@Data
public class KpImportVO {

    private boolean dryRun;

    /** 实际使用的难度阈值（≤ 该值为 basic）。 */
    private int threshold;

    /** 全部标签清单（含建议排除项与原因），供教练复核勾选。 */
    private List<TagRow> tags = new ArrayList<>();

    /** 将创建（或已创建/复用）的知识点及题数统计。 */
    private List<KpPlan> kps = new ArrayList<>();

    /** 题目归属明细：每题只归一个知识点。 */
    private List<ProblemRow> problems = new ArrayList<>();

    /** 汇总计数。 */
    private Map<String, Object> summary = new LinkedHashMap<>();

    /** 标签清单行。 */
    @Data
    public static class TagRow {
        private Long tagId;
        private String name;
        private String dimension;
        private Integer level;
        private Boolean isLeaf;
        private Long parentId;
        private Integer sortOrder;
        private String path;
        /** 关联在用题数（problem.deleted=false）。 */
        private long problemCount;
        /** 是否建议排除。 */
        private boolean suggestedExclude;
        /** 排除原因（suggestedExclude=true 时有值）。 */
        private String excludeReason;
        /** 本次是否被选中导入。 */
        private boolean selected;
    }

    /** 知识点计划行。 */
    @Data
    public static class KpPlan {
        /** 落库后的 kp id（dryRun 时为 null）。 */
        private Long kpId;
        private String name;
        private Integer sortOrder;
        /** 来源标签 id（合并组为多个）。 */
        private List<Long> tagIds = new ArrayList<>();
        /** 来源标签名（合并组为多个）。 */
        private List<String> tagNames = new ArrayList<>();
        private boolean merged;
        /** 分配到该点的题数（可落库的，难度非 NULL）。 */
        private int problemCount;
        private int basicCount;
        private int advCount;
        /** 难度为 NULL 被跳过的题数。 */
        private int skippedNullDifficulty;
        /** 是否复用了同名已存在知识点（落库时）。 */
        private boolean reusedExisting;
    }

    /** 题目归属行。 */
    @Data
    public static class ProblemRow {
        private Long problemId;
        private String pid;
        private String title;
        private Integer difficulty;
        /** 命中的候选标签（已保留集合内）。 */
        private List<Long> candidateTagIds = new ArrayList<>();
        /** 最终选中的标签 id（null = 未归属，如全部候选被排除/难度 NULL）。 */
        private Long winnerTagId;
        private String kpName;
        private String level;
        /** 跳过原因：null 表示会正常写入。 */
        private String skipReason;
    }
}
