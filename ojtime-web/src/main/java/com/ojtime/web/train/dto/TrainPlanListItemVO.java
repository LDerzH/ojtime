package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 计划列表项。 */
@Data
public class TrainPlanListItemVO {
    private Long id;
    private String title;
    private String scope;
    private Long clazzId;
    private String clazzName;
    private Long studentId;
    private String studentName;
    private String status;
    /** 版本号（P2）。 */
    private Integer version;
    private Integer nodeCount;
    private Integer problemCount;
    private String mode;
    /** 155：训练来源 free | teach_plan。 */
    private String source;
    /** 是否为模板。 */
    private Boolean isTemplate;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    /** 最近的 AI 生成任务状态（异步）：running | done | failed；无任务为 null。 */
    private String genStatus;
    /** 最近生成任务 id（“查看生成结果”按钮用）。 */
    private Long genTaskId;
}
