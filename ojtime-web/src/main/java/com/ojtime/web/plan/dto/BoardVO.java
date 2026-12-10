package com.ojtime.web.plan.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.util.List;

/**
 * 教练掌握表数据（方案 §3.3 ⑧，B6 前端直接消费）。
 *
 * <p>行为学生（分页）、列为知识点（40~60 个不分页）；无 student_kp 行的格子
 * 合成 unlearned 零值。columnStats 基于全班学生统计，不受分页影响。
 * attention / gaps 第一步留空数组，第二、三步再填。</p>
 */
@Data
public class BoardVO {

    private ClassBrief clazz;

    private List<KpBrief> kps;

    private List<StudentRow> students;

    private List<ColumnStat> columnStats;

    /** 第二步「需要关注」，第一步恒空。 */
    private List<Object> attention = List.of();

    /** 第三步「缺题清单」，第一步恒空。 */
    private List<Object> gaps = List.of();

    private long total;

    private int page;

    private int size;

    @Data
    public static class ClassBrief {
        private Long id;
        private String name;

        public ClassBrief() {
        }

        public ClassBrief(Long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    @Data
    public static class KpBrief {
        private Long kpId;
        private String name;
        private Integer sortOrder;

        public KpBrief() {
        }

        public KpBrief(Long kpId, String name, Integer sortOrder) {
            this.kpId = kpId;
            this.name = name;
            this.sortOrder = sortOrder;
        }
    }

    @Data
    public static class Cell {
        private Long kpId;
        private String state;
        private Integer solved;
        private Integer solvedAdv;
        private Integer failStreak;

        public Cell() {
        }

        public Cell(Long kpId, String state, Integer solved, Integer solvedAdv, Integer failStreak) {
            this.kpId = kpId;
            this.state = state;
            this.solved = solved;
            this.solvedAdv = solvedAdv;
            this.failStreak = failStreak;
        }
    }

    @Data
    public static class StudentRow {
        private Long userId;
        private String username;
        private String realname;
        private Integer status;
        private List<Cell> cells;
    }

    @Data
    public static class ColumnStat {
        private Long kpId;

        /** 全班学生数（分母，不含分页）。 */
        private int total;

        private int masteredCount;

        private int learningCount;

        private int retestCount;

        private int unlearnedCount;

        /** 掌握占比 0~1，保留 4 位小数；total=0 时为 0。 */
        private BigDecimal masteredRatio;
    }
}
