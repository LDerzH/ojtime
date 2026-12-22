package com.ojtime.web.paste.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/** 云剪贴板视图（单条详情；157）。 */
@Data
public class PasteVO {

    private String shortId;

    private String title;

    private String content;

    private String visibility;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;

    /** 当前查看者是否为作者本人（用于前端显示编辑/删除按钮） */
    private boolean owner;

    /** 作者用户名（公开条目展示用；查不到为空） */
    private String ownerName;
    private Long ownerId;
}
