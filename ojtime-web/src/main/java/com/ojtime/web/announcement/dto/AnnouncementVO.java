package com.ojtime.web.announcement.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 公告视图对象（详情 / 管理列表）。
 *
 * <p>公开列表出于体积考虑不返回 content（置 null），
 * 详情与管理员列表返回完整正文。</p>
 */
@Data
public class AnnouncementVO {

    private Long id;
    private Long campusId;

    private String title;

    /** 正文（markdown）；公开列表为 null */
    private String content;

    private Boolean highlight;

    private Integer pin;

    private Boolean published;

    private Long views;

    private Long ownerId;

    /** 是否进站弹窗提醒（阶段176） */
    private Boolean popup;

    /** 弹窗截止时间（阶段176） */
    private OffsetDateTime popupDeadline;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
