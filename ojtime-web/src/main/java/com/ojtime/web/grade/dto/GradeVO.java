package com.ojtime.web.grade.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 年级字典项 VO（阶段49）。
 */
@Data
public class GradeVO {

    private Long id;

    private String name;

    /** 校区 id（多校区改造 P1） */
    private Long campusId;

    /** 校区名（展示用） */
    private String campusName;

    private Integer sort;

    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
