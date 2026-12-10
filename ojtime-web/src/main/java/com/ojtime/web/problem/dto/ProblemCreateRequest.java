package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 创建题目请求体。
 */
@Data
public class ProblemCreateRequest {

    /** 展示编号，如 1001（必填，全局唯一） */
    private String pid;

    /** 标题（必填） */
    private String title;

    /** 难度 1-10 */
    private Integer difficulty;

    /** 时限毫秒（必填，>0） */
    private Integer timeMs;

    /** 内存限制 KB（必填，>0） */
    private Integer memoryKb;

    /** 类型：normal / spj / objective / answer */
    private String type;

    /** 题目总分（默认 100） */
    private Integer totalScore;

    /** 题面 markdown */
    private String content;

    /** 客观题标准答案 JSON（题号 → [标准答案, 分值]），仅 type=objective 使用 */
    private String objectiveAnswers;

    /** 是否公开，默认 true */
    private Boolean isPublic;

    /** 防AI蜜罐变量名（留空则用全局默认） */
    private String antiAiVar;
}
