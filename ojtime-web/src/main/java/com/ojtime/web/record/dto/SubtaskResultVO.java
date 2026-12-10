package com.ojtime.web.record.dto;

import lombok.Data;

/**
 * 子任务得分汇总 VO（阶段66，结果页展示用）。
 *
 * <p>由判题内核 {@code SubtaskScorer} 计算后回写到 {@code record.subtask_results}（JSON），
 * 查询提交详情时解析返回。</p>
 */
@Data
public class SubtaskResultVO {

    /** 子任务 id */
    private String id;

    /** 该子任务实际得分 */
    private Integer score;

    /** 该子任务满分 */
    private Integer maxScore;

    /** 前置依赖是否满足（false 表示因依赖未满分而得 0） */
    private Boolean eligible;
}
