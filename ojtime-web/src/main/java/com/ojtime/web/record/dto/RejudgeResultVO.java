package com.ojtime.web.record.dto;

import lombok.Data;

/**
 * 重测执行结果 VO。
 */
@Data
public class RejudgeResultVO {

    /** 重测范围：record（单条）/ problem（整题） */
    private String scope;

    /** 目标 id：单条时为 record_id；整题时为 problem_id */
    private Long targetId;

    /** 关联题目 id */
    private Long problemId;

    /** 本次实际重置（受影响）的记录数 */
    private int affected;

    /** 本次跳过的记录数（如判题中 JUDGING 的记录） */
    private int skipped;
}
