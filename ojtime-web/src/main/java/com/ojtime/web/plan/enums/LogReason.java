package com.ojtime.web.plan.enums;

/**
 * 状态变化日志原因（落库 {@code student_kp_log.reason}，varchar(32)）。
 *
 * <ul>
 *   <li>{@link #JUDGE} 评测事件触发的状态迁移</li>
 *   <li>{@link #TEACH} 上课勾选后的下游开放</li>
 *   <li>{@link #OPEN} 下游开放检查自动开放（unlearned → learning）</li>
 *   <li>{@link #MANUAL} 教练手动改状态</li>
 *   <li>{@link #INIT} 单点设起点</li>
 *   <li>{@link #BATCH_INIT} 批量设起点</li>
 *   <li>{@link #RETEST_FAIL} 复测失败回退（retest → learning，计数清零、fail_streak 不变）</li>
 * </ul>
 */
public final class LogReason {

    /** 评测触发。 */
    public static final String JUDGE = "judge";
    /** 上课勾选。 */
    public static final String TEACH = "teach";
    /** 下游开放检查。 */
    public static final String OPEN = "open";
    /** 教练手动改状态。 */
    public static final String MANUAL = "manual";
    /** 单点设起点。 */
    public static final String INIT = "init";
    /** 批量设起点。 */
    public static final String BATCH_INIT = "batch_init";
    /** 复测失败。 */
    public static final String RETEST_FAIL = "retest_fail";

    private LogReason() {
    }
}
