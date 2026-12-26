package com.ojtime.web.announcement.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 公告。字段与 schema-stage12-announcement.sql 保持一致。
 *
 * <p>对齐 HydroOJ announce 插件的精简版：title/content（markdown）、
 * highlight（高亮/红字）、pin（置顶权重）、published（是否发布）、views（浏览量）。</p>
 */
@Data
@TableName("announcement")
public class Announcement {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 标题，最长 200 字符 */
    private String title;

    /** 正文（markdown） */
    private String content;

    /** 高亮标识（醒目/红字置顶展示） */
    private Boolean highlight;

    /** 置顶权重（整数，越大越靠前；默认 0 不置顶） */
    private Integer pin;

    /** 是否发布（false=草稿/隐藏） */
    private Boolean published;

    /** 校区 id（多校区改造 P3b）：NULL = 全校公告 */
    @com.baomidou.mybatisplus.annotation.TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.ALWAYS)
    private Long campusId;

    /** 浏览量 */
    private Long views;

    /** 是否进站弹窗提醒（阶段176，默认 false） */
    private Boolean popup;

    /** 弹窗截止时间（popup=true 时必填；过期不再弹，阶段176） */
    private OffsetDateTime popupDeadline;

    /** 发布人 id（可选） */
    private Long ownerId;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
