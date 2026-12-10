package com.ojtime.web.objective.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 客观题作答草稿（阶段67）。字段与 {@code schema-stage67-objective-draft.sql} 保持一致。
 *
 * <p>每 {@code (user_id, problem_id)} 一条（表上有唯一约束），存该生该题的最新作答草稿，
 * 用于跨设备同步：进入题目页优先读服务端草稿，localStorage 仅作离线兜底。</p>
 */
@Data
@TableName("objective_draft")
public class ObjectiveDraft {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户 id */
    private Long userId;

    /** 题目 id */
    private Long problemId;

    /** 作答 JSON 文本，形如 {@code {"1":"A","2":["A","C"]}}（题号→答案；多选为数组） */
    private String answers;

    /** 最近保存时间 */
    private OffsetDateTime updatedAt;
}
