package com.ojtime.web.changelog.dto;

import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * 更新日志 VO。
 */
@Data
public class ChangelogVO {

    private Long id;
    private String version;
    private LocalDate releasedAt;
    private String items;
    private String note;
    private Long createdBy;
    private String createdByName;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
