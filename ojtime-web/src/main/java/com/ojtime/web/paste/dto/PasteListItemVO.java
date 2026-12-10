package com.ojtime.web.paste.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 云剪贴板列表行（157，我的列表）。 */
@Data
public class PasteListItemVO {

    private String shortId;

    private String title;

    private String visibility;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 相对站点根的链接：/paste/{shortId} */
    private String url;
}
