package com.ojtime.web.contest.ai.dto;

import lombok.Data;

import java.util.List;

/** 批量生成 AI 分析请求。 */
@Data
public class ContestAiAnalysisGenerateRequest {

    /** 要分析的学生用户 ID 列表；为空表示分析榜单全部学生 */
    private List<Long> userIds;

    /** 是否强制重新生成（忽略已有缓存） */
    private Boolean forceRegenerate;
}
