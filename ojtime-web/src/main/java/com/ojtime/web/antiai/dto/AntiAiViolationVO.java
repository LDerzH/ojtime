package com.ojtime.web.antiai.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 作弊违规记录 VO（管理后台列表用）。
 */
@Data
public class AntiAiViolationVO {

    private Long id;

    private Long userId;
    private String username;
    private String realname;

    private Long recordId;

    private Long problemId;
    private String problemPid;
    private String problemTitle;

    private Long contestId;
    private String contestTitle;

    private String matchedVar;

    private String codeSnippet;

    private String actionTaken;

    private OffsetDateTime createdAt;

    /** 是否已撤销 */
    private Boolean revoked;

    /** 撤销时间 */
    private OffsetDateTime revokedAt;

    /** 撤销人 user_id */
    private Long revokedBy;

    /** 撤销人用户名 */
    private String revokedByUsername;

    /** 撤销原因 */
    private String revokeReason;

    /** 来源：auto / manual */
    private String source;

    /** 手动标记原因 */
    private String manualReason;

    /** 升级级别（1=基础处罚 / 2 / 3 / 4） */
    private Integer escalationLevel;
}
