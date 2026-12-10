package com.ojtime.web.plan.setting;

import com.ojtime.web.setting.SystemSettingService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 学习规划参数门面（方案 §1.6 / §2.9）。
 *
 * <p>10+ 参数全部存 {@code system_setting}（{@code plan.} 前缀），默认值登记在
 * {@code SettingDefaults.DEFAULTS}，管理后台保存即热生效——本类无缓存，
 * 每次 getter 都经 {@link SystemSettingService#getRaw(String)} 实时读库，
 * 与全站「热生效」模式一致。非法/空白值回落到调用方给定的兜底默认。</p>
 *
 * <p>B1 只提供读取能力；写仍走通用 {@code PUT /api/admin/settings}（白名单已含 plan.* key）。</p>
 */
@Service
public class PlanSettings {

    // ---------------- 兜底默认（与 SettingDefaults 中的登记保持一致） ----------------
    public static final int DEFAULT_GROUP_SIZE = 3;
    public static final int DEFAULT_GROUP_RETEST_MAX = 2;
    public static final int DEFAULT_RETEST_SOLVED_REQUIRED = 2;
    public static final int DEFAULT_RETEST_ADV_REQUIRED = 1;
    public static final int DEFAULT_RETEST_INTERVAL_DAYS = 3;
    public static final int DEFAULT_LEARNING_MAX_ACTIVE = 2;
    public static final int DEFAULT_HELP_SOLUTION_UNLOCK_FAILS = 3;
    public static final int DEFAULT_HELP_DEGRADE_FAIL_STREAK = 2;
    public static final int DEFAULT_AI_REVIEW_DAILY_LIMIT = 10;
    public static final int DEFAULT_AI_REVIEW_PER_PROBLEM_LIMIT = 3;
    public static final int DEFAULT_BOARD_INACTIVE_DAYS = 7;
    public static final int DEFAULT_BOARD_STUCK_DAYS = 7;
    public static final int DEFAULT_CONVERT_ADV_MIN_DIFFICULTY = 3;

    private final SystemSettingService settingService;

    public PlanSettings(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    /** 每组题数。 */
    public int groupSize() {
        return intVal(PlanSettingKeys.GROUP_SIZE, DEFAULT_GROUP_SIZE);
    }

    /** 每组复测题上限。 */
    public int groupRetestMax() {
        return intVal(PlanSettingKeys.GROUP_RETEST_MAX, DEFAULT_GROUP_RETEST_MAX);
    }

    /** 进入待复测需自己做出题数。 */
    public int retestSolvedRequired() {
        return intVal(PlanSettingKeys.RETEST_SOLVED_REQUIRED, DEFAULT_RETEST_SOLVED_REQUIRED);
    }

    /** 进入待复测其中提高题要求。 */
    public int retestAdvRequired() {
        return intVal(PlanSettingKeys.RETEST_ADV_REQUIRED, DEFAULT_RETEST_ADV_REQUIRED);
    }

    /** 复测间隔天数。 */
    public int retestIntervalDays() {
        return intVal(PlanSettingKeys.RETEST_INTERVAL_DAYS, DEFAULT_RETEST_INTERVAL_DAYS);
    }

    /** 同时推进的学习中知识点上限。 */
    public int learningMaxActive() {
        return intVal(PlanSettingKeys.LEARNING_MAX_ACTIVE, DEFAULT_LEARNING_MAX_ACTIVE);
    }

    /** 题解解锁所需未 AC 提交数（第二步用）。 */
    public int solutionUnlockFails() {
        return intVal(PlanSettingKeys.HELP_SOLUTION_UNLOCK_FAILS, DEFAULT_HELP_SOLUTION_UNLOCK_FAILS);
    }

    /** 自动降级连续没做出阈值（第二步用）。 */
    public int degradeFailStreak() {
        return intVal(PlanSettingKeys.HELP_DEGRADE_FAIL_STREAK, DEFAULT_HELP_DEGRADE_FAIL_STREAK);
    }

    /** AI 看代码每日上限（第二步用）。 */
    public int aiReviewDailyLimit() {
        return intVal(PlanSettingKeys.AI_REVIEW_DAILY_LIMIT, DEFAULT_AI_REVIEW_DAILY_LIMIT);
    }

    /** AI 看代码每题上限（第二步用）。 */
    public int aiReviewPerProblemLimit() {
        return intVal(PlanSettingKeys.AI_REVIEW_PER_PROBLEM_LIMIT, DEFAULT_AI_REVIEW_PER_PROBLEM_LIMIT);
    }

    /** 看板「没在练」天数阈值（第二步看板用）。 */
    public int boardInactiveDays() {
        return intVal(PlanSettingKeys.BOARD_INACTIVE_DAYS, DEFAULT_BOARD_INACTIVE_DAYS);
    }

    /** 看板「卡住」天数阈值（第二步看板用）。 */
    public int boardStuckDays() {
        return intVal(PlanSettingKeys.BOARD_STUCK_DAYS, DEFAULT_BOARD_STUCK_DAYS);
    }

    /** 难度批量转换阈值：difficulty ≤ 该值为 basic；NULL 难度题跳过。 */
    public int convertAdvMinDifficulty() {
        return intVal(PlanSettingKeys.CONVERT_ADV_MIN_DIFFICULTY, DEFAULT_CONVERT_ADV_MIN_DIFFICULTY);
    }

    /**
     * 全量参数快照（管理端/回归验证用）。
     * 返回 key → 当前生效值（字符串形态，与 system_setting 存储口径一致）。
     */
    public Map<String, String> snapshot() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(PlanSettingKeys.GROUP_SIZE, String.valueOf(groupSize()));
        m.put(PlanSettingKeys.GROUP_RETEST_MAX, String.valueOf(groupRetestMax()));
        m.put(PlanSettingKeys.RETEST_SOLVED_REQUIRED, String.valueOf(retestSolvedRequired()));
        m.put(PlanSettingKeys.RETEST_ADV_REQUIRED, String.valueOf(retestAdvRequired()));
        m.put(PlanSettingKeys.RETEST_INTERVAL_DAYS, String.valueOf(retestIntervalDays()));
        m.put(PlanSettingKeys.LEARNING_MAX_ACTIVE, String.valueOf(learningMaxActive()));
        m.put(PlanSettingKeys.HELP_SOLUTION_UNLOCK_FAILS, String.valueOf(solutionUnlockFails()));
        m.put(PlanSettingKeys.HELP_DEGRADE_FAIL_STREAK, String.valueOf(degradeFailStreak()));
        m.put(PlanSettingKeys.AI_REVIEW_DAILY_LIMIT, String.valueOf(aiReviewDailyLimit()));
        m.put(PlanSettingKeys.AI_REVIEW_PER_PROBLEM_LIMIT, String.valueOf(aiReviewPerProblemLimit()));
        m.put(PlanSettingKeys.BOARD_INACTIVE_DAYS, String.valueOf(boardInactiveDays()));
        m.put(PlanSettingKeys.BOARD_STUCK_DAYS, String.valueOf(boardStuckDays()));
        m.put(PlanSettingKeys.CONVERT_ADV_MIN_DIFFICULTY, String.valueOf(convertAdvMinDifficulty()));
        return m;
    }

    private int intVal(String key, int fallback) {
        String raw = settingService.getRaw(key);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
