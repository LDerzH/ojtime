package com.ojtime.web.record;

/**
 * 「当前用户在某题的最高分/AC 状态」展示字段（myStatus）的格式化工具。
 *
 * <p>口径统一为：</p>
 * <ul>
 *   <li>已 AC（存在任一 AC 提交）→ {@code "AC"}（前端显示绿色）；</li>
 *   <li>未 AC 但有已判提交 → 最高分数字符串（如 {@code "80"}）；</li>
 *   <li>无任何已判提交 → {@code null}（前端显示「—」/空）。</li>
 * </ul>
 */
public final class SubmitStatusSupport {

    private SubmitStatusSupport() {
    }

    /**
     * 把「是否 AC + 最高分」格式化为 myStatus 字符串。
     *
     * @param ac       是否存在 AC 提交（可为 null）
     * @param maxScore 已判提交的最高分（可为 null）
     * @return "AC" / 最高分数字符串 / null
     */
    public static String format(Boolean ac, Integer maxScore) {
        if (Boolean.TRUE.equals(ac)) {
            return "AC";
        }
        if (maxScore == null) {
            return null;
        }
        return String.valueOf(maxScore);
    }
}
