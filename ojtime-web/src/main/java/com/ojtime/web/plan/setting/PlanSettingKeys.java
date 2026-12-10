package com.ojtime.web.plan.setting;

/**
 * 学习规划 10+ 参数的 system_setting key（方案 §2.9）。
 *
 * <p>全部走 {@code system_setting} 表、{@code plan.} 前缀；默认值在
 * {@code SettingDefaults.DEFAULTS} 登记，经 {@link PlanSettings} 类型化读取，
 * 管理后台「站点设置」保存即热生效（{@code SystemSettingService.getRaw} 每次实时读库）。</p>
 */
public final class PlanSettingKeys {

    /** 每组题数（默认 3）。 */
    public static final String GROUP_SIZE = "plan.group.size";
    /** 每组复测题上限（默认 2）。 */
    public static final String GROUP_RETEST_MAX = "plan.group.retest-max";
    /** 进入待复测需自己做出题数（默认 2）。 */
    public static final String RETEST_SOLVED_REQUIRED = "plan.retest.solved-required";
    /** 进入待复测其中提高题要求（默认 1；无提高题可做时降为 0 并登记缺题）。 */
    public static final String RETEST_ADV_REQUIRED = "plan.retest.adv-required";
    /** 复测间隔天数（默认 3）。 */
    public static final String RETEST_INTERVAL_DAYS = "plan.retest.interval-days";
    /** 同时推进的学习中知识点上限（默认 2）。 */
    public static final String LEARNING_MAX_ACTIVE = "plan.learning.max-active";
    /** 题解解锁所需未 AC 提交数（默认 3；第二步帮助体系使用）。 */
    public static final String HELP_SOLUTION_UNLOCK_FAILS = "plan.help.solution-unlock-fails";
    /** 自动降级连续没做出阈值（默认 2；第二步使用）。 */
    public static final String HELP_DEGRADE_FAIL_STREAK = "plan.help.degrade-fail-streak";
    /** AI 看代码每日上限（默认 10；第二步使用）。 */
    public static final String AI_REVIEW_DAILY_LIMIT = "plan.ai-review.daily-limit";
    /** AI 看代码每题上限（默认 3；第二步使用）。 */
    public static final String AI_REVIEW_PER_PROBLEM_LIMIT = "plan.ai-review.per-problem-limit";
    /** 看板「没在练」天数阈值（默认 7；第二步看板使用）。 */
    public static final String BOARD_INACTIVE_DAYS = "plan.board.inactive-days";
    /** 看板「卡住」天数阈值（默认 7；第二步看板使用）。 */
    public static final String BOARD_STUCK_DAYS = "plan.board.stuck-days";
    /** 难度批量转换阈值：difficulty ≤ 该值为 basic（默认 3；NULL 难度跳过）。 */
    public static final String CONVERT_ADV_MIN_DIFFICULTY = "plan.convert.adv-min-difficulty";

    private PlanSettingKeys() {
    }
}
