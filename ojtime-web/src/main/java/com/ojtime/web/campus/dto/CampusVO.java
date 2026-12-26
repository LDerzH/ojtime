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

    /** OIerDb 获奖数据匹配校名（换行分隔） */
    private String oierSchools;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
