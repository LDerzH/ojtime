package com.ojtime.web.teachplan.dto;

import lombok.Data;

/** 阶段达标判定 · 班级汇总（156 Slice2）。 */
@Data
public class StagePassSummaryVO {
    /** ac_ratio | all_ac | exam_pass | manual */
    private String type;
    /** ac_ratio / exam_pass 的阈值（默认 0.8）。 */
    private Double threshold;
    /** 至少多少名学生达标（默认 1；配置为班级人数即「全员」）。 */
    private Integer minStudents;
    private Integer totalStudents;
    /** 达标人数。 */
    private Integer passedCount;
    /** 未达标人数（157 Slice3 掉队预警）。 */
    private Integer notPassedCount;
    /** 明显掉队人数（未达标且通过率 < lagThreshold，157 Slice3）。 */
    private Integer laggingCount;
    /** 掉队判定阈值 = 达标阈值 × 0.5（157 Slice3，用于前端说明与高亮）。 */
    private Double lagThreshold;
    /** 是否可推进（passedCount >= minStudents；manual 恒 true 由老师定）。 */
    private Boolean canAdvance;
    /** 是否已自动判定（manual / 未关联考试 / 未复盘 等为 false）。 */
    private Boolean judged;
    private String message;
}
