package com.ojtime.web.training.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 训练题单列表项 VO。
 */
@Data
public class TrainingListItemVO {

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

    private OffsetDateTime createdAt;

    /** 所属校区 id（多校区 R8：前端判定 training.edit.any 是否在本校区） */
    private Long campusId;
}
