package com.ojtime.web.plan.enums;

import java.util.Set;

/**
 * 缺题登记状态（落库 {@code problem_gap.status}）。
 *
 * <ul>
 *   <li>{@link #OPEN} 待补题（按 kp+level 部分唯一索引合并）</li>
 *   <li>{@link #CLOSED} 已关闭（新题上架后自动关闭，第三步实现；历史可多条）</li>
 * </ul>
 */
public final class GapStatus {

    /** 待补题。 */
    public static final String OPEN = "open";
    /** 已关闭。 */
    public static final String CLOSED = "closed";

    /** 全量合法值（与库 CHECK 约束保持一致）。 */
    public static final Set<String> ALL = Set.of(OPEN, CLOSED);

    private GapStatus() {
    }

    /** 是否合法缺题状态。 */
    public static boolean isValid(String status) {
        return status != null && ALL.contains(status);
    }
}
