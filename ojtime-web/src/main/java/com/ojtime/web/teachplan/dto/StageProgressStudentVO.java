package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 阶段达标判定 · 单个学生的结果（156 Slice2）。
 *
 * <p>{@code requiredCount}/{@code solvedCount} 为该生在该阶段对应训练里的「必做题」口径
 * （不含已跳过课次，复用 {@code TrainProgressService} 的节点完成判定）。</p>
 */
@Data
public class StageProgressStudentVO {
    private Long userId;
    private String username;
    /** 必做题数（0 表示该训练没有可判定的必做题）。 */
    private Integer requiredCount;
    /** 已 AC 的必做题数。 */
    private Integer solvedCount;
    /** 必做题 AC 比例（0~1，四舍五入 4 位）。 */
    private Double ratio;
    /** 是否达标（按 pass_rule 口径）。 */
    private Boolean passed;
    /** 是否明显掉队（未达标且通过率低于掉队阈值，157 Slice3）。 */
    private Boolean lagging;
    /** 未通过的必做题（用于「谁还差哪几题」）。 */
    private List<StageMissingProblemVO> missing = new ArrayList<>();
}
