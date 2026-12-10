package com.ojtime.web.training.dto;

import lombok.Data;

/**
 * 训练题单内单个题目 VO（含当前用户完成状态）。
 */
@Data
public class TrainingProblemVO {

    private Long problemId;

    private String pid;

    private String title;

    private Integer difficulty;

    private Integer sortOrder;

    /** 当前用户是否已 AC 该题（学生视角；教师/管理员为 null） */
    private Boolean solved;

    /**
     * 当前用户在该题的提交状态（当前登录用户）：
     * {@code "AC"}（已通过） / 最高分数字符串（如 "80"） / {@code null}（无提交）。
     */
    private String myStatus;
}
