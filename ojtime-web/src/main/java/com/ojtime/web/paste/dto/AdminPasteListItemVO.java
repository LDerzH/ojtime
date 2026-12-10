package com.ojtime.web.paste.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 云剪贴板后台管理列表行（157）。 */
@Data
public class AdminPasteListItemVO {

    private Long id;

    private String shortId;

    private String title;

    private Long authorId;

    /** 作者用户名（查不到为空）。 */
    private String authorName;

    /** 可见性：private | public */
    private String visibility;

    /** 内容字节数（UTF-8）。 */
    private int contentBytes;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 相对站点根的链接：/paste/{shortId} */
    private String url;
}
