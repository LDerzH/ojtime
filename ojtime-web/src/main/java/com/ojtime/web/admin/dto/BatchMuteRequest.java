package com.ojtime.web.admin.dto;

import lombok.Data;

import java.util.List;

/**
 * 批量禁言请求体（阶段100）。
 *
 * <p>与单条禁言 {@code MuteApplyRequest} 兼容：{@code uids} 为被禁言用户列表，
 * {@code scope} 为范围（post / solution / record / pm），{@code durationSeconds} 为
 * 时长（{@code null}=永久），{@code reason} 为原因。</p>
 */
@Data
public class BatchMuteRequest {

    /** 被禁言用户 users.id 列表。 */
    private List<Long> uids;

    /** 禁言范围（见 {@code MuteScope}）。 */
    private List<String> scope;

    /** 时长（秒）；{@code null} 或省略 = 永久。 */
    private Integer durationSeconds;

    /** 原因（可空）。 */
    private String reason;
}
