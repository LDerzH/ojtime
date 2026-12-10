package com.ojtime.web.plan.enums;

import java.util.Set;

/**
 * 题目-知识点标注难度档位（落库 {@code problem_kp.level} / {@code problem_gap.level} /
 * {@code student_kp_solve.level}）。
 *
 * <ul>
 *   <li>{@link #BASIC} 基础题（批量转换默认：difficulty ≤ plan.convert.adv-min-difficulty）</li>
 *   <li>{@link #ADV} 提高题</li>
 * </ul>
 */
public final class KpLevel {

    /** 基础。 */
    public static final String BASIC = "basic";
    /** 提高。 */
    public static final String ADV = "adv";

    /** 全量合法值（与库 CHECK 约束保持一致）。 */
    public static final Set<String> ALL = Set.of(BASIC, ADV);

    private KpLevel() {
    }

    /** 是否合法档位。 */
    public static boolean isValid(String level) {
        return level != null && ALL.contains(level);
    }
}
