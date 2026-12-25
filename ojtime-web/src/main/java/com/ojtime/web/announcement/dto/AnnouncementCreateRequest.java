package com.ojtime.web.announcement.dto;

import lombok.Data;

/**
 * 创建公告请求体。
 */
@Data
public class AnnouncementCreateRequest {

    /** 标题，必填（≤200 字符） */
    /** 校区 id（可选；NULL = 全校公告，需校级权限） */
    private Long campusId;

    private String title;

    /** 正文（markdown），可选 */
    private String content;

    /** 高亮标识，缺省 false */
    private Boolean highlight;

    /** 置顶权重（≥0），缺省 0 */
    private Integer pin;

    /** 是否发布，缺省 true */
    private Boolean published;

    /** 是否进站弹窗提醒，缺省 false（阶段176）；为 true 时 popupDeadline 必填 */
    private Boolean popup;

    /** 弹窗截止时间（popup=true 时必填，阶段176） */
    private java.time.OffsetDateTime popupDeadline;
}
