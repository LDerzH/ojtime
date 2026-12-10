package com.ojtime.web.paste.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 云剪贴板后台详情（157，含全文；管理员可看任意条目含 private）。 */
@Data
public class AdminPasteDetailVO {

    private Long id;

    private String shortId;

    private String title;

    /** 内容全文（Markdown 原文）。 */
    private String content;

    private Long ownerId;

    /** 作者用户名（查不到为空）。 */
    private String ownerName;

    /** 可见性：private | public */
    private String visibility;

    private int contentBytes;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 相对站点根的链接：/paste/{shortId} */
    private String url;
}
