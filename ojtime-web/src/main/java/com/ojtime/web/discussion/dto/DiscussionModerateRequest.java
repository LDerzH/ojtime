package com.ojtime.web.discussion.dto;

import lombok.Data;

/**
 * 版主操作请求体（字段全可选，仅更新非 null 字段）。
 */
@Data
public class DiscussionModerateRequest {

    private Boolean pinned;

    private Boolean featured;

    private Boolean locked;
}
