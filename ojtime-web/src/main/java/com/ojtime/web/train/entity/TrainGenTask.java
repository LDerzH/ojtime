package com.ojtime.web.train.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 训练计划「AI 生成任务」（表 {@code train_gen_task}）。
 *
 * <p>AI 生成在后台线程执行，避免同步 HTTP 请求超时（Cloudflare 100s → 524）。
 * 前端拿到 {@code taskId} 后轮询 {@link #status}；即使前端关闭，后台仍会跑完并写回计划。</p>
 */
@Data
@TableName("train_gen_task")
public class TrainGenTask {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 关联的训练计划 id（创建时已落库的占位草稿）。 */
    private Long planId;

    /** kind=student 时的学生 id（按学生单独生成个人方案）。 */
    private Long studentId;

    /** plan（整计划生成）| student（学生个人方案生成）。 */
    private String kind;

    /** 触发教师。 */
    private Long ownerTeacherId;

    /** running | done | failed */
    private String status;

    /** 请求的选题模式（ai | rule | auto）。 */
    private String mode;

    /** 结果模式（done 时有值）：ai | rule | ai_failed。 */
    private String resultMode;

    /** 提示/建议（JSON 数组字符串，done 时有值）。 */
    private String suggestions;

    /** 人类可理解的失败原因（failed / ai_failed 时有值）。 */
    private String error;

    /** 生成参数快照（JSON；学生个人方案生成用于后台重建参数）。 */
    private String params;

    private OffsetDateTime createdAt;

    private OffsetDateTime updatedAt;
}
