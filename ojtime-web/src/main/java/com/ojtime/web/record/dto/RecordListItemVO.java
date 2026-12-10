package com.ojtime.web.record.dto;

import lombok.Data;

import java.time.OffsetDateTime;

/**
 * 提交记录列表项 VO（「我的提交」分页列表用）。
 *
 * <p>仅含列表展示字段；题目标题/编号关联 problem 表补齐。</p>
 */
@Data
public class RecordListItemVO {

    /** 记录 id（与 recordId 同值，兼容前端已有字段名） */
    private Long id;

    /** 记录 id（任务约定字段名） */
    private Long recordId;

    /** 提交人 user id（阶段182） */
    private Long userId;

    /** 提交人用户名（阶段182） */
    private String username;

    /** 提交人真实姓名（阶段182；按隐私规则可能为 null，前端回退 username） */
    private String realname;

    /** 是否被标记为作弊者（AI 作弊）：true 时用户名显示为灰色 */
    private Boolean flaggedCheater;

    private Long problemId;

    /** 题目展示编号，如 1000（关联 problem） */
    private String problemPid;

    /** 题目标题（关联 problem） */
    private String problemTitle;

    /** 语言标识：cpp / python / java */
    private String language;

    /** 判题状态：WAITING / AC / WA / TLE ... */
    private String status;

    private Integer score;

    /** 最大耗时，毫秒 */
    private Integer timeMs;

    /** 最大内存，KB */
    private Integer memoryKb;

    private OffsetDateTime createdAt;

    /** 所属比赛 id（非比赛提交为 null）；用于盲测判定与前端标识 */
    private Long contestId;

    /**
     * 是否盲测屏蔽中（OI 赛制比赛未结束时为 true）。
     *
     * <p>true 时 status/score 已置空，前端应渲染为「未知」而非「未提交」。</p>
     */
    private Boolean blind;
}
