package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.util.List;

/** 禁言请求体（{@code POST /api/admin/mute}）。 */
@Data
public class MuteApplyRequest {

    /** 被禁言用户 users.id */
    private Long uid;

    /** 禁言范围：post / solution / record / pm */
    private List<String> scope;

    /** 时长（秒）；null 或 &lt;=0 视为永久 */
    private Long durationSeconds;

    /** 原因（可空，&lt;=500 字） */
    private String reason;
}
