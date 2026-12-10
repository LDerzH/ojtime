package com.ojtime.web.problem;

import com.ojtime.web.problem.dto.ProblemPageVO;

import java.util.Locale;

/**
 * 题目服务的纯静态辅助（无状态、无依赖）。
 *
 * <p>从 {@link ProblemService} 抽出，仅做字符串/枚举归一化，行为完全等价。</p>
 */
final class ProblemSupport {

    private ProblemSupport() {
    }

    static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** trim 后为空则返回 null，否则返回 trim 后的值 */
    static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    static Integer normalizeDifficulty(Integer difficulty) {
        if (difficulty == null) {
            return null;
        }
        // 2026-11-03 站长定：难度改为 9 档（1 红 … 8 黑、9 黑），去掉旧的第 10 档
        if (difficulty < 1 || difficulty > 9) {
            throw new IllegalArgumentException("difficulty 必须在 1-9 之间");
        }
        return difficulty;
    }

    static String normalizeType(String type) {
        if (type == null || type.isBlank()) {
            return "normal";
        }
        String t = type.trim().toLowerCase(Locale.ROOT);
        if (!"normal".equals(t) && !"spj".equals(t) && !"objective".equals(t)
                && !"answer".equals(t) && !"interactive".equals(t)) {
            throw new IllegalArgumentException("type 仅支持 normal / spj / interactive / objective / answer");
        }
        return t;
    }

    static ProblemPageVO emptyPage(long page, long size) {
        ProblemPageVO vo = new ProblemPageVO();
        vo.setTotal(0);
        vo.setPage(page);
        vo.setSize(size);
        return vo;
    }
}
