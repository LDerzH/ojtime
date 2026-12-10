package com.ojtime.web.training.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 训练题单详情 VO（含有序题目列表 + 当前用户完成情况）。
 */
@Data
public class TrainingDetailVO {

    private Long id;

    private String title;

    private String description;

    private Boolean isPublic;

    /** 可见范围：public / clazz / private */
    private String visibility;

    private Long clazzId;

    private String clazzName;

    private Long ownerId;

    private String ownerUsername;

    private Integer problemCount;

    /** 当前用户已 AC 题目数 */
    private Integer completedCount;

    private OffsetDateTime createdAt;

    private List<TrainingProblemVO> problems = new ArrayList<>();
}
