package com.ojtime.judge.score;

import java.util.Arrays;
import java.util.List;

/**
 * 测试点分数分配器：按「题目总分」给各测试点平均分配分值，余数「从后往前逐个 +1」
 * 分给最后几个测试点，保证默认规则下各点分数之和 <b>恰等于</b> 题目总分。
 *
 * <p>规则（站长确认）：</p>
 * <ul>
 *   <li>余数 1：总分 100、3 个点 → 33 + 33 + 34。</li>
 *   <li>余数 >1：总分 100、7 个点 → base = 14，余数 2 → 最后 2 个点各 +1，
 *       即 {@code [14,14,14,14,14,15,15]}（14×5 + 15×2 = 100）。</li>
 * </ul>
 *
 * <p>本类纯 Java、零依赖，供判题内核与 web 侧（测试点分数预览 / 一键重算）共用。</p>
 */
public final class CaseScoreAllocator {

    private CaseScoreAllocator() {
    }

    /**
     * 按默认规则分配各测试点分数。
     *
     * @param totalScore 题目总分（负数按 0 处理）
     * @param caseCount  测试点个数（&le;0 返回空数组）
     * @return 长度为 {@code caseCount} 的数组，第 i 项为第 i 个测试点（从 0 计）的分数，
     *         其和恰好等于 {@code max(0, totalScore)}
     */
    public static int[] allocate(int totalScore, int caseCount) {
        if (caseCount <= 0) {
            return new int[0];
        }
        int total = Math.max(0, totalScore);
        int[] scores = new int[caseCount];
        int base = total / caseCount;
        int remainder = total % caseCount;
        Arrays.fill(scores, base);
        // 余数从最后一个测试点往前逐个 +1（余数必然 < caseCount，绝不会越界）
        for (int i = caseCount - 1; i >= 0 && remainder > 0; i--, remainder--) {
            scores[i] += 1;
        }
        return scores;
    }

    /**
     * 解析某题的「最终各测试点满分」：
     * 若显式给出的列表长度与测试点数一致则以其为准（允许总和不等于总分），
     * 否则按默认规则用总分平均分配（余数给后点）。
     *
     * @param explicitScores 显式设置的每点分数（可为 null / 长度不足）
     * @param totalScore     题目总分
     * @param caseCount      测试点个数
     * @return 长度为 {@code caseCount} 的数组；显式值中的 null / 负数按 0 处理
     */
    public static int[] resolve(List<Integer> explicitScores, int totalScore, int caseCount) {
        if (caseCount <= 0) {
            return new int[0];
        }
        if (explicitScores != null && explicitScores.size() == caseCount) {
            int[] arr = new int[caseCount];
            for (int i = 0; i < caseCount; i++) {
                Integer v = explicitScores.get(i);
                arr[i] = v == null ? 0 : Math.max(0, v);
            }
            return arr;
        }
        return allocate(totalScore, caseCount);
    }
}
