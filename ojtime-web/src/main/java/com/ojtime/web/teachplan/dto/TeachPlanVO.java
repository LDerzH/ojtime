package com.ojtime.web.teachplan.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** 教学计划（列表项 / 详情，155 Slice1）。 */
@Data
public class TeachPlanVO {
    private Long id;
    private String title;
    private Long gradeId;
    private String gradeName;
    private String term;
    private String description;
    private Long ownerId;
    private String ownerName;
    /** site | teacher */
    private String scope;
    /** 当前用户是否可编辑（站点共享=有 train.manage 即可改；个人=创建者/全量）。 */
    private Boolean editable;
    private Integer stageCount;
    private List<TeachPlanStageVO> stages = new ArrayList<>();
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
