package com.ojtime.web.problem.dto;

import lombok.Data;

import java.util.List;

/**
 * 设置题目「各测试点分数」的请求体（阶段62）。
 *
 * <p>scores 为整数数组，长度须等于测试点数；传入 null / 空数组表示清空显式设置，
 * 回退到「按题目总分默认规则分配（余数给后点）」。显式设置时不要求总和等于总分。</p>
 */
@Data
public class CaseScoresRequest {

    private List<Integer> scores;
}
