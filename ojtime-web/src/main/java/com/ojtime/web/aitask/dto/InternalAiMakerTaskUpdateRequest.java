package com.ojtime.web.aitask.dto;

/**
 * 造题 agent 回填任务的内部请求体（POST /api/internal/ai-task-update）。
 *
 * <p>所有业务字段可空：agent 可只更新部分字段（如先把 status 置 running，完成时再回填结果）。
 * 但 {@code status} 若给出，必须是 queued|running|done|failed 之一。</p>
 *
 * @param secret     内部鉴权密钥（必须等于 pmforward.replySecret）
 * @param taskId     目标任务 id（必填）
 * @param status     状态（可空：不更新）
 * @param result     结果 / 说明 Markdown（可空：不更新）
 * @param problemId  造出的题目内部 id（可空：不更新）
 * @param problemPid 造出的题号（可空：不更新）
 * @param error      失败原因（可空：不更新）
 */
public record InternalAiMakerTaskUpdateRequest(
        String secret,
        Long taskId,
        String status,
        String result,
        Long problemId,
        String problemPid,
        String error) {
}
