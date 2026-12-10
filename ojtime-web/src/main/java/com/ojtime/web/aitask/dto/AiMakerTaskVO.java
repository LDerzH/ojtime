package com.ojtime.web.aitask.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 造题任务视图（GET /api/ai-task/{id} 与列表项）。
 */
@Data
public class AiMakerTaskVO {

    private Long id;

    /** 提交者 users.id */
    private Long userId;

    private String username;

    private String prompt;

    /** queued | running | done | failed */
    private String status;

    private String result;

    private Long problemId;

    private String problemPid;

    private String error;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
