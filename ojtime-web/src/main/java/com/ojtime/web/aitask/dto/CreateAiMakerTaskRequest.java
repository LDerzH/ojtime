package com.ojtime.web.aitask.dto;

/**
 * 创建 AI 造题任务请求体（POST /api/ai-task）。
 *
 * @param prompt 老师的造题需求（非空，长度上限由 service 校验）
 */
public record CreateAiMakerTaskRequest(String prompt) {
}
