package com.ojtime.web.version.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 内容版本历史（统一表）。字段与 schema-content-version.sql 保持一致。
 *
 * <p>每条记录是「某次操作（edit/delete/rollback）发生<b>之前</b>」的内容快照。
 * 用 {@code content_type} 区分公告 / 讨论帖 / 讨论回复 / 题解。</p>
 */
@Data
@TableName("content_version")
public class ContentVersion {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 内容类型：announcement / discussion / discussion_reply / solution（见 {@code ContentTypes}）。 */
    private String contentType;

    /** 内容 id（对应各自内容表的主键）。 */
    private Long contentId;

    /** 版本号（同一内容内自增，从 1 起）。 */
    private Integer versionNo;

    /** 标题（回复无标题，为 null）。 */
    private String title;

    /** 正文（markdown）。 */
    private String content;

    /** 动作：edit / delete / rollback（见 {@code ContentActions}）。 */
    private String action;

    /** 操作人 users.id（可空）。 */
    private Long operatorId;

    private OffsetDateTime createdAt;
}
