package com.ojtime.web.stats.dto;

import lombok.Data;

/**
 * 题目简表（训练矩阵列头 / 已 AC 题目）。
 */
@Data
public class ProblemBriefVO {

    private Long id;

    private String pid;

    private String title;
}
