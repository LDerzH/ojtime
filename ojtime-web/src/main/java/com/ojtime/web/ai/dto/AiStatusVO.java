package com.ojtime.web.ai.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** AI 答疑状态（GET /api/ai/status）。 */
@Data
public class AiStatusVO {

    /** 管理员是否开启 AI 答疑 */
    private boolean enabled;

    /** 是否至少有一个「启用且完整」的服务商 */
    private boolean configured;

    /** 所在班级是否开启 AI 答疑（教师/管理员恒为 true；学生按所在班级并集） */
    private boolean classEnabled = true;

    /** 剩余可提问总次数（= 今日免费剩余 + 额度池剩余） */
    private long remainToday;

    /** 每日上限（便于前端展示；enabled=false 时仍返回） */
    private int dailyLimit;

    /** 今日免费额度剩余（不含额度池） */
    private long dayRemain;

    /** 额度池剩余（哇点兑换，跨天有效） */
    private int creditRemain;

    /** 可用（启用且完整）的服务商名，按优先级排序（供前端展示） */
    private List<String> providerNames = new ArrayList<>();

    public AiStatusVO() {
    }

    public AiStatusVO(boolean enabled, boolean configured, long remainToday, int dailyLimit,
                      List<String> providerNames) {
        this.enabled = enabled;
        this.configured = configured;
        this.remainToday = remainToday;
        this.dailyLimit = dailyLimit;
        this.providerNames = providerNames == null ? new ArrayList<>() : providerNames;
    }
}
