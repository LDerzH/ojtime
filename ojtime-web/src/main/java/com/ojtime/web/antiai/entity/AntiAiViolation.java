package com.ojtime.web.antiai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 作弊违规记录。
 */
@Data
@TableName("anti_ai_violation")
public class AntiAiViolation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long recordId;

    private Long problemId;

    private Long contestId;

    /** 命中的变量名 */
    private String matchedVar;

    /** 代码片段（前 500 字符） */
    private String codeSnippet;

    /** 执行的处罚动作描述 */
    private String actionTaken;

    private OffsetDateTime createdAt;

    /** 是否已撤销 */
    private Boolean revoked;

    /** 撤销时间 */
    private OffsetDateTime revokedAt;

    /** 撤销人 user_id */
    private Long revokedBy;

    /** 撤销原因 */
    private String revokeReason;

    /** 来源：auto（自动检测）/ manual（手动标记） */
    private String source;

    /** 处罚前的原始角色 ID 列表（JSON 数组文本） */
    private String originalRoleIds;

    /** 手动标记原因 */
    private String manualReason;

    /** 升级级别（1=基础处罚 / 2 / 3 / 4，见 AntiAiService.resolveEscalationLevel） */
    private Integer escalationLevel;
}
