package com.ojtime.web.record.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 重测日志条目 VO（重测历史列表项）。
 */
@Data
public class RejudgeLogVO {

    private Long id;

    /** record（单条）/ problem（整题） */
    private String scope;

    /** 单条时为 record_id；整题时为 problem_id */
    private Long targetId;

    private Long problemId;

    /** 本次影响的记录数 */
    private Integer recordCount;

    /** 跳过的记录数 */
    private Integer skippedCount;

    private Long operatorId;

    private String operatorName;

    private OffsetDateTime createdAt;
}
