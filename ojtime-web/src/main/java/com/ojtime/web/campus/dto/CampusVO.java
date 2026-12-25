package com.ojtime.web.campus.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 校区 VO。
 */
@Data
public class CampusVO {

    private Long id;

    private String name;

    private String code;

    private Integer sort;

    private Boolean enabled;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
