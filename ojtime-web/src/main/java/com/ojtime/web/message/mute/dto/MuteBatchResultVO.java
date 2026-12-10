package com.ojtime.web.message.mute.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 批量禁言 / 解封结果（{@code POST /api/admin/mute/batch} 与 {@code /batch-lift}）。
 *
 * <p>语义：<b>逐条独立</b>，已处于目标状态的用户自动跳过（不计成功也不计失败），
 * 返回 {@code applied}（成功应用的用户 id）与 {@code skipped}（跳过明细）。</p>
 */
@Data
public class MuteBatchResultVO {

    /** 请求（去重后）目标数。 */
    private int requested;

    /** 成功应用（禁言 / 解封）的用户 id。 */
    private List<Long> applied = new ArrayList<>();

    /** 跳过的用户明细。 */
    private List<MuteSkipVO> skipped = new ArrayList<>();

    /** 记一条成功。 */
    public void addApplied(Long uid) {
        applied.add(uid);
    }

    /** 记一条跳过。 */
    public void addSkip(Long uid, String reason) {
        MuteSkipVO s = new MuteSkipVO();
        s.setUid(uid);
        s.setReason(reason);
        skipped.add(s);
    }
}
