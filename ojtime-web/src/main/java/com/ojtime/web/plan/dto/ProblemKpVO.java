package com.ojtime.web.plan.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 题目标注视图。 */
@Data
public class ProblemKpVO {

    private Long problemId;
    private String pid;
    private String title;
    private Integer difficulty;

    /** 未标注时以下字段为 null。 */
    private Long kpId;
    private String kpName;
    private String level;

    private OffsetDateTime updatedAt;
}
