package com.ojtime.web.antiai.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 作弊全班通报的班主任确认记录。
 *
 * <p>L3 升级不直接通报全班，而是先给班主任问一句：要不要通报、要不要点名。</p>
 */
@Data
@TableName("anti_ai_broadcast")
public class AntiAiBroadcast {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 对应的违规记录 id（anti_ai_violation.id） */
    private Long violationId;

    /** 命中的学生 users.id */
    private Long userId;

    /** 班级 id */
    private Long clazzId;

    /** 班主任（clazz.owner_id） */
    private Long teacherId;

    /** PENDING / SENT / DECLINED / EXPIRED */
    private String status;

    /** 已通报时：是否点名 */
    private Boolean showName;

    private Long decidedBy;

    private OffsetDateTime decidedAt;

    private OffsetDateTime createdAt;

    private OffsetDateTime expiresAt;
}
