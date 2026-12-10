package com.ojtime.web.aimaker.dto;

/**
 * 造题 agent 回填对话消息的内部请求（POST /api/internal/ai-maker-reply）（173）。
 *
 * <p>这是 agent「说话」的通道：agent 每收到一条派发消息，处理后用本接口把回复写入会话，
 * 前端轮询即可看到。</p>
 *
 * @param secret     内部鉴权密钥（必须等于 pmforward.replySecret）
 * @param sessionId  会话 id（必填）
 * @param content    回复内容（Markdown；必填）
 * @param problemId  建成题目的内部 id（可选；建题成功时回填）
 * @param problemPid 建成题号（可选；建题成功时回填，前端渲染成链接）
 */
public record InternalAiMakerReplyRequest(
        String secret,
        Long sessionId,
        String content,
        Long problemId,
        String problemPid) {
}
