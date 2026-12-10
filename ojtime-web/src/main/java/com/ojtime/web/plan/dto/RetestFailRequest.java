package com.ojtime.web.plan.dto;

import lombok.Data;

import java.util.List;

/**
 * 复测失败手动处理请求（B3 提供方法与管理入口，B5 评测回调接同一服务方法）。
 *
 * <p>效果：retest → learning，solved / solvedAdv 清零，failStreak 保持不变，
 * 写 reason=retest_fail 日志。当前不是 retest 态的格子整体 400 拒绝（不部分成功）。</p>
 */
@Data
public class RetestFailRequest {

    private List<Long> studentIds;

    private List<Long> kpIds;

    /** 备注，写入 log.note。 */
    private String note;
}
