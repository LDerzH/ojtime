package com.ojtime.web.announcement.dto;

import lombok.Data;

/**
 * 更新公告请求体（字段全可选，仅更新非 null 字段）。
 */
@Data
public class AnnouncementUpdateRequest {

    /** 校区 id（可选；NULL = 全校公告，需校级权限） */
    private Long campusId;
    private Boolean schoolWide;

    private String title;

    private String content;

    private Boolean highlight;

    private Integer pin;

    private Boolean published;

    /** 是否进站弹窗提醒（阶段176）；传 true 时需同时传 popupDeadline */
    private Boolean popup;

    /** 弹窗截止时间（阶段176）；传 null 且 popup=true 时视为清空截止（不允许，会校验） */
    private java.time.OffsetDateTime popupDeadline;
}
