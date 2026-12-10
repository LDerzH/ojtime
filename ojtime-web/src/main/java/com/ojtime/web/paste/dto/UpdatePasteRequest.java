package com.ojtime.web.paste.dto;

import lombok.Data;

/** 编辑云剪贴板请求（157，仅作者本人）。 */
@Data
public class UpdatePasteRequest {

    /** 标题（可空，≤200 字） */
    private String title;

    /** 内容（Markdown 原文，必填，≤100KB） */
    private String content;

    /** 可见性：private | public */
    private String visibility;
}
