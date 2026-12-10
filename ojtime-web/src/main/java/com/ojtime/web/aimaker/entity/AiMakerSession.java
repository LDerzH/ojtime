package com.ojtime.web.aimaker.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 造题 · 对话会话（173）。字段与 {@code schema-ai-maker-chat.sql} 的 {@code ai_maker_session} 一致。
 *
 * <p>老师与造题 agent 多轮讨论；仅在 finalize（老师确认上传）后由 agent 建题，
 * 建成后把题号写入 {@code problemId} / {@code problemPid}。</p>
 */
@Data
@TableName("ai_maker_session")
public class AiMakerSession {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 提出人 users.id */
    private Long userId;

    /** 提出人用户名快照 */
    private String username;

    /** 会话标题（取首条消息摘要） */
    private String title;

    /** 状态：active（进行中）/ closed（已结束）/ stuck（卡住，重试后仍未回复） */
    private String status;

    /** 已重试派发次数（watchdog 用） */
    private Integer retryCount;

    /** 建成题目的内部 id（problem.id） */
    private Long problemId;

    /** 建成题号（problem.pid） */
    private String problemPid;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
