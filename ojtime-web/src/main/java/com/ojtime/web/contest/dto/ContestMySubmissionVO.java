package com.ojtime.web.contest.dto;

import lombok.Data;

/**
 * 「我的提交状态」单题代表提交 VO（阶段180）。
 *
 * <p>由 {@code GET /api/contests/{id}/my-submissions} 返回，供比赛题目列表展示
 * 「我的提交状态」列使用。按赛制差异化：</p>
 * <ul>
 *   <li>ACM：已 AC → {@code displayMode="ac"}（AC · Xmin）；未 AC 有提交 → {@code "attempts"}（-N）。</li>
 *   <li>OI：进行中 → {@code "blind"}（只给次数与取代码用 recordId，status/score 为 null）；
 *       结束后 → {@code "score"}（最高分）。</li>
 *   <li>IOI / LEDO：{@code "score"}（最高分）。</li>
 *   <li>无提交：attempts=0、recordId=null、displayMode=null。</li>
 * </ul>
 */
@Data
public class ContestMySubmissionVO {

    /** 题目 id（前端按 problemId 与题目列表对齐） */
    private Long problemId;

    /** 我在该题的终态提交数；无提交为 0 */
    private Integer attempts;

    /** 代表提交 id（用于取详情/代码）；无提交为 null。OI 进行中返回最后一次提交 id。 */
    private Long recordId;

    /** 代表提交状态；OI 进行中（盲测）为 null */
    private String status;

    /** 代表提交得分；OI 进行中（盲测）为 null */
    private Integer score;

    /** ACM 首次 AC 用时（分钟，自开赛起）；非 ACM 或未 AC 为 null */
    private Integer solvedMinutes;

    /**
     * 前端渲染模式：
     * {@code ac}（ACM 已AC，显示「AC · Xmin」）/ {@code attempts}（ACM 未AC，显示「-N」）/
     * {@code blind}（OI 进行中，显示「已提交（N 次）」）/ {@code score}（显示分数）；
     * 无提交为 null（前端显示「—」）。
     */
    private String displayMode;
}
