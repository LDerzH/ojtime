package com.ojtime.web.aitask.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * AI 造题任务（172）。字段与 {@code schema-ai-task.sql} 的 {@code ai_maker_task} 表一致。
 *
 * <p>老师在前端「AI 造题」卡片提交需求 → 本表落一条 queued → 异步调 OpenClaw 造题 agent →
 * agent 通过内部接口回填 running/done/failed 与结果。</p>
 *
 * <p><b>注意</b>：表名是 {@code ai_maker_task}，不是 {@code ai_task}——后者已被 P3-A
 * AI 基础设施（{@code AiGeneration}/{@code schema-p3a-ai-infra.sql}）占用，二者语义不同，
 * 切勿混用。</p>
 */
@Data
@TableName("ai_maker_task")
public class AiMakerTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 提交者 users.id */
    private Long userId;

    /** 提交者用户名快照（便于列表展示，避免 join） */
    private String username;

    /** 老师的原始需求 */
    private String prompt;

    /** 状态：queued（排队中）| running（进行中）| done（完成）| failed（失败） */
    private String status;

    /** agent 回填的结果 / 说明（Markdown） */
    private String result;

    /** 若成功造题：题目内部 id（problem.id） */
    private Long problemId;

    /** 若成功造题：题号（problem.pid） */
    private String problemPid;

    /** 失败原因 */
    private String error;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
