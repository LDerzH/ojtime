package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 更新题目请求体（字段全部可选，仅更新传入的非空字段）。
 */
@Data
public class ProblemUpdateRequest {

    /** 展示编号（可选，变更时校验全局唯一） */
    private String pid;

    private String title;

    /** 难度 1-10 */
    private Integer difficulty;

    private Integer timeMs;

    private Integer memoryKb;

    /** normal / spj / objective / answer */
    private String type;

    /** 题目总分（默认 100；>0） */
    private Integer totalScore;

    private String content;

    /** 客观题标准答案 JSON（题号 → [标准答案, 分值]），仅 type=objective 使用 */
    private String objectiveAnswers;

    private Boolean isPublic;

    /** 防AI蜜罐变量名（留空/不传则不修改；设为空字符串则清除，使用全局默认） */
    private String antiAiVar;
}
