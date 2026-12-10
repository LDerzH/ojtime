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

    private Integer sort;

    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
