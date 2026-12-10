package com.ojtime.web.plan.enums;

import java.util.Set;

/**
 * 帮助等级（落库 {@code record.aid_level_at_submit}；第二步帮助体系上线后写真实等级）。
 *
 * <ul>
 *   <li>{@link #NONE} 无帮助（第一步恒为此值；「自己做出」= AC 且 NONE）</li>
 *   <li>{@link #HINT} 看过思路提示</li>
 *   <li>{@link #AI} 用过 AI 答疑/AI 看代码</li>
 *   <li>{@link #SOLUTION} 看过官方题解</li>
 * </ul>
 */
public final class AidLevel {

    /** 无帮助。 */
    public static final String NONE = "none";
    /** 思路提示。 */
    public static final String HINT = "hint";
    /** AI 帮助。 */
    public static final String AI = "ai";
    /** 官方题解。 */
    public static final String SOLUTION = "solution";

    /** 全量合法值（与库 CHECK 约束保持一致）。 */
    public static final Set<String> ALL = Set.of(NONE, HINT, AI, SOLUTION);

    private AidLevel() {
    }

    /** 是否合法帮助等级。 */
    public static boolean isValid(String level) {
        return level != null && ALL.contains(level);
    }
}
