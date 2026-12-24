package com.ojtime.web.antiai.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** AI 作弊全班通报确认记录 VO。 */
@Data
public class AntiAiBroadcastVO {

    private Long id;

    private Long violationId;

    private Long userId;
    private String username;
    private String realname;

    private Long clazzId;
    private String clazzName;

    private Long teacherId;
    private String teacherUsername;

    /** PENDING / SENT / DECLINED / EXPIRED */
    private String status;

    /** 已通报时：是否点名 */
    private Boolean showName;

    private Long decidedBy;
    private String decidedByUsername;
    private OffsetDateTime decidedAt;

    private OffsetDateTime createdAt;
    private OffsetDateTime expiresAt;
}
