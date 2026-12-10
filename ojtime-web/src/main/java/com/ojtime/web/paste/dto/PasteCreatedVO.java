package com.ojtime.web.paste.dto;

import lombok.Data;

/** 新建成功返回（157）：短码 + 相对链接，前端拼 origin 后复制。 */
@Data
public class PasteCreatedVO {

    private final String shortId;

    /** 相对站点根的链接：/paste/{shortId} */
    private final String url;

    public PasteCreatedVO(String shortId) {
        this.shortId = shortId;
        this.url = "/paste/" + shortId;
    }
}
