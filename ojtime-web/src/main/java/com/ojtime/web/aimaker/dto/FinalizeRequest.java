package com.ojtime.web.aimaker.dto;

/**
 * 确认上传（finalize）请求体（POST /api/ai-maker/session/{id}/finalize）（173）。
 *
 * @param pid 老师指定的题号（可空；留空 = agent 自动取 T 系列下一个空号）
 */
public record FinalizeRequest(String pid) {
}
