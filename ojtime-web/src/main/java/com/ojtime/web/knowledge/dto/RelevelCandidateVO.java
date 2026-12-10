package com.ojtime.web.knowledge.dto;

import lombok.Data;

/**
 * 「待重标」候选（在用题当前难度 + 建议映射，仅提示，不自动执行）。
 */
@Data
public class RelevelCandidateVO {

    private Long problemId;
    private String pid;
    private String title;
    /** 当前难度（1–10）。 */
    private Integer currentDifficulty;
    /** 建议难度（按方案 §5.2 单调映射，仅参考）。 */
    private Integer suggestedDifficulty;
    /** 建议难度是否与当前不同（= 需要人工重标）。 */
    private boolean changeRequired;
    /** 建议说明。 */
    private String reason;
}
