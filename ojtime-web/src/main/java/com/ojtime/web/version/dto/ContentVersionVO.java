package com.ojtime.web.version.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 历史版本展示 VO（列表 / 单版正文 / 回滚返回）。
 */
@Data
public class ContentVersionVO {

    private Long id;

    private String contentType;

    private Long contentId;

    private Integer versionNo;

    private String title;

    private String content;

    /** 动作：edit / delete / rollback。 */
    private String action;

    private Long operatorId;

    /** 操作人用户名（users.username），批量回填，可空。 */
    private String operatorName;

    private OffsetDateTime createdAt;
}
