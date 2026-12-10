package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量禁言请求体（{@code POST /api/admin/mute/batch}）。
 *
 * <p>与单条 {@link MuteApplyRequest} 兼容：{@code uids} 为被禁言用户列表。</p>
 */
@Data
public class MuteBatchRequest {

    /** 目标用户 users.id 列表。 */
    private List<Long> uids;

    /** 禁言范围：post / solution / record / pm（批量禁言必填）。 */
    private List<String> scope;

    /** 时长（秒）；{@code null} 或 {@code <=0} 视为永久。 */
    private Long durationSeconds;

    /** 原因（可空，&lt;=500 字）。 */
    private String reason;
}
