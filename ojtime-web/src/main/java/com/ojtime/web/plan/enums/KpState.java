package com.ojtime.web.plan.enums;

import java.util.Set;

/**
 * 知识点掌握四态（落库 {@code student_kp.state} / {@code student_kp_log.from_state,to_state}）。
 *
 * <p>全库零 pg enum，状态值一律 {@code varchar + CHECK}，本类仅作 Java 侧常量与校验，
 * 不使用 Java {@code enum} 持久化。</p>
 * <ul>
 *   <li>{@link #UNLEARNED} 未学（无 student_kp 行时的语义默认值）</li>
 *   <li>{@link #LEARNING} 学习中</li>
 *   <li>{@link #RETEST} 待复测</li>
 *   <li>{@link #MASTERED} 掌握（终态，练习题不再改变状态）</li>
 * </ul>
 */
public final class KpState {

    /** 未学。 */
    public static final String UNLEARNED = "unlearned";
    /** 学习中。 */
    public static final String LEARNING = "learning";
    /** 待复测。 */
    public static final String RETEST = "retest";
    /** 掌握。 */
    public static final String MASTERED = "mastered";

    /** 全量合法值（与库 CHECK 约束保持一致）。 */
    public static final Set<String> ALL = Set.of(UNLEARNED, LEARNING, RETEST, MASTERED);

    private KpState() {
    }

    /** 是否合法状态值。 */
    public static boolean isValid(String state) {
        return state != null && ALL.contains(state);
    }
}
