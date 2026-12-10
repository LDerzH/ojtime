package com.ojtime.web.paste.dto;

import lombok.Data;

/** 云剪贴板后台编辑请求（157）。 */
@Data
public class AdminPasteUpdateRequest {

    /** 标题（可空，≤200 字）。 */
    private String title;

    /** 内容（Markdown 原文，必填，≤100KB）。 */
    private String content;

    /** 可见性：private | public */
    private String visibility;
}
