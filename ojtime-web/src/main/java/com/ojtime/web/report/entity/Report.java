package com.ojtime.web.report.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 内容举报。字段与 schema-stage26-banner.sql 保持一致。
 *
 * <p>{@code target_type} 取值 {@code discussion} | {@code reply}，
 * {@code target_id} 对应 discussion.id / discussion_reply.id；
 * {@code status} 取值 pending（待处理）| resolved（已处理-已删内容）| ignored（已忽略）。</p>
 */
@Data
@TableName("report")
public class Report {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 举报目标类型：discussion | reply */
    private String targetType;

    /** 举报目标 id（discussion.id / discussion_reply.id） */
    private Long targetId;

    /** 举报人 users.id */
    private Long reporterId;

    /** 举报原因，最长 255 字符 */
    private String reason;

    /** 处理状态：pending | resolved | ignored */
    private String status;

    private OffsetDateTime createdAt;

    private String resolutionReason;

    private OffsetDateTime handledAt;

    private Long handledBy;
}
