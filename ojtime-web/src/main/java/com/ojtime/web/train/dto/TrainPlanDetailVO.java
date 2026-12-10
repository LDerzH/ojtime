package com.ojtime.web.train.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 计划详情。 */
@Data
public class TrainPlanDetailVO {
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
    private String mode;
    private TrainDirectionDTO direction;
    private List<TrainNodeVO> nodes = new ArrayList<>();
    /** 建议建新题提示（缺失知识点/难度）+ 其它提示。 */
    private List<String> suggestions = new ArrayList<>();
    /** 版本快照列表（P3：版本回滚用）。 */
    private List<TrainPlanVersionVO> versions = new ArrayList<>();
    /** P4 班级面板：全班学生列表（仅 scope=class 时填充）。 */
    private List<TrainStudentSummaryVO> students = new ArrayList<>();
    /** P4 班级面板：已单独调整（有个人覆盖）的学生人数。 */
    private Integer overriddenCount;
    /** 155：训练来源 free | teach_plan（回显）。 */
    private String source;
    /** 155：来源教学阶段 id（自由模式为 null）。 */
    private Long teachStageId;
    /** 155：来源教学阶段序号（回显）。 */
    private Integer teachStageSeq;
    /** 是否为模板。 */
    private Boolean isTemplate;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
