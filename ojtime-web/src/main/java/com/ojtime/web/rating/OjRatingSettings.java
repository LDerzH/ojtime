package com.ojtime.web.rating;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OJ 积分参数配置（阶段「144-OJ积分」）。
 *
 * <p>存于 {@code system_setting}（键见常量），读取走 {@link #load()}（默认值兜底，供重算 / 读取热路径），
 * 写入走 {@link #update(Map)}（权限 {@code system.setting}，写审计）。所有参数不写死。</p>
 *
 * <p><b>无域概念</b>：自研站题库不分区，忽略设计稿里的多域设置（{@code domainScope} 仅保留兼容）。</p>
 */
@Service
public class OjRatingSettings {

    public static final String KEY_ENABLED = "rating.enabled";
    public static final String KEY_WINDOW_DAYS = "rating.windowDays";
    public static final String KEY_WEIGHT_BASE = "rating.weight.base";
    public static final String KEY_WEIGHT_RATIO = "rating.weight.ratio";
    public static final String KEY_WEIGHT_OVERRIDES = "rating.weight.overrides";
    public static final String KEY_THRESHOLD_DEFAULT = "rating.threshold.default";
    public static final String KEY_THRESHOLD_PER_DIFFICULTY = "rating.threshold.perDifficulty";
    public static final String KEY_THRESHOLD_NULL = "rating.threshold.null";
    public static final String KEY_ALPHA = "rating.alpha";
    public static final String KEY_NULL_WEIGHT = "rating.nullDifficultyWeight";
    public static final String KEY_CONTEST_ENABLED = "rating.contest.enabled";
    public static final String KEY_CONTEST_K = "rating.contest.k";
    public static final String KEY_CONTEST_BASE = "rating.contest.base";
    public static final String KEY_BEHAVIOR_ENABLED = "rating.behavior.enabled";
    public static final String KEY_BEHAVIOR_K = "rating.behavior.k";
    public static final String KEY_BEHAVIOR_CAP_DAYS = "rating.behavior.capDays";
    public static final String KEY_VIOLATION_ENABLED = "rating.violation.enabled";
    public static final String KEY_VIOLATION_PENALTIES = "rating.violation.penalties";
    public static final String KEY_VIOLATION_DECAY = "rating.violation.decayPerMonth";
    public static final String KEY_DISPLAY_MODE = "rating.display.mode";
    public static final String KEY_DISPLAY_MAX = "rating.display.max";
    public static final String KEY_DISPLAY_TREF = "rating.display.tRef";
    public static final String KEY_DISPLAY_REFRATIO = "rating.display.refRatio";
    public static final String KEY_DISPLAY_GAMMA = "rating.display.gamma";
    public static final String KEY_DISPLAY_LOG_BASE = "rating.display.logBase";
    public static final String KEY_DISPLAY_LOG_K = "rating.display.logK";
    public static final String KEY_DISPLAY_LOG_MAX = "rating.display.logMax";
    /** 兼容保留：仅当 {@link #KEY_DISPLAY_MODE} = linear 时生效（旧线性缩放）。 */
    public static final String KEY_DISPLAY_SCALE = "rating.display.scale";
    public static final String KEY_DISPLAY_DECIMALS = "rating.display.decimals";
    public static final String KEY_TIER_MODE = "rating.tier.mode";
    public static final String KEY_TIER_THRESHOLDS = "rating.tier.thresholds";
    public static final String KEY_TIER_PERCENTILES = "rating.tier.percentiles";
    public static final String KEY_RECALC_CRON = "rating.recalc.cron";
    public static final String KEY_TIEBREAK = "rating.tiebreak";
    public static final String KEY_NOTE = "rating.note";

    /** 未评定难度的内部键。 */
    public static final int NULL_DIFFICULTY = -1;

    // ---- 默认值 ----
    private static final boolean DEF_ENABLED = true;
    private static final int DEF_WINDOW_DAYS = 365;
    private static final double DEF_WEIGHT_BASE = 8d;
    private static final double DEF_WEIGHT_RATIO = 1.8d;
    /** 最终推荐权重表（整数值，见设计稿 §3.2）。 */
    private static final String DEF_WEIGHT_OVERRIDES =
            "{\"0\":8,\"1\":15,\"2\":26,\"3\":47,\"4\":85,\"5\":150,\"6\":270,\"7\":490,\"8\":880,\"9\":1580,\"10\":2850}";
    private static final int DEF_THRESHOLD_DEFAULT = 25;
    private static final String DEF_THRESHOLD_PER_DIFFICULTY =
            "{\"0\":15,\"1\":40,\"2\":30,\"3\":30,\"4\":25,\"5\":25,\"6\":25,\"7\":20,\"8\":15,\"9\":10,\"10\":6}";
    private static final int DEF_THRESHOLD_NULL = 40;
    private static final double DEF_ALPHA = 1.0d;
    private static final double DEF_NULL_WEIGHT = 15d;
    private static final boolean DEF_CONTEST_ENABLED = true;
    private static final double DEF_CONTEST_K = 5d;
    private static final int DEF_CONTEST_BASE = 1200;
    private static final boolean DEF_BEHAVIOR_ENABLED = true;   // 站长确认口径：行为分启用
    private static final double DEF_BEHAVIOR_K = 5d;
    private static final int DEF_BEHAVIOR_CAP_DAYS = 100;
    private static final boolean DEF_VIOLATION_ENABLED = true;  // 站长确认口径：违规扣分启用
    private static final String DEF_VIOLATION_PENALTIES =
            "{\"sensitiveText\":20,\"sensitiveImage\":20,\"mute\":50,\"report\":30}";
    private static final double DEF_VIOLATION_DECAY = 0.9d;
    /** 展示模式：log=对数（默认，永不封顶、有上限保护）；curve=曲线饱和（旧默认）；linear=旧线性缩放（兼容）。 */
    private static final String DEF_DISPLAY_MODE = "log";
    private static final double DEF_DISPLAY_MAX = 1000d;
    /** 参考总分：默认参数下 total≈3000 时展示值 ≈ 950（0.95×1000）。 */
    private static final double DEF_DISPLAY_TREF = 3000d;
    private static final double DEF_DISPLAY_REFRATIO = 0.95d;
    private static final double DEF_DISPLAY_GAMMA = 2.0d;
    /** 对数展示模式默认参数：total=100→214, 500→497, 2000→796, 5000→1002, 10000→1160。 */
    private static final double DEF_DISPLAY_LOG_BASE = 65d;
    private static final double DEF_DISPLAY_LOG_K = 230d;
    private static final double DEF_DISPLAY_LOG_MAX = 9999d;
    private static final double DEF_DISPLAY_SCALE = 1.0d;
    private static final int DEF_DISPLAY_DECIMALS = 0;
    /** 段位模式：percentile=百分位动态划分（默认，永远保持稀缺性）；fixed=固定分（旧模式，兼容）。 */
    private static final String DEF_TIER_MODE = "percentile";
    /** 固定分档阈值（按展示值 0~1000 分 8 档：红橙黄绿青蓝紫黑）——旧模式用。 */
    private static final String DEF_TIER_THRESHOLDS =
            "[{\"key\":\"red\",\"max\":99}," +
            "{\"key\":\"orange\",\"max\":199}," +
            "{\"key\":\"yellow\",\"max\":299}," +
            "{\"key\":\"green\",\"max\":399}," +
            "{\"key\":\"cyan\",\"max\":549}," +
            "{\"key\":\"blue\",\"max\":699}," +
            "{\"key\":\"purple\",\"max\":849}," +
            "{\"key\":\"black\",\"max\":1000}]";
    /** 百分位档位（topPercent=3 表示前 3% 是黑段，最后 red 兜底到 100%）。 */
    private static final String DEF_TIER_PERCENTILES =
            "[{\"key\":\"black\",\"topPercent\":3}," +
            "{\"key\":\"purple\",\"topPercent\":10}," +
            "{\"key\":\"blue\",\"topPercent\":25}," +
            "{\"key\":\"cyan\",\"topPercent\":45}," +
            "{\"key\":\"green\",\"topPercent\":65}," +
            "{\"key\":\"yellow\",\"topPercent\":80}," +
            "{\"key\":\"orange\",\"topPercent\":92}," +
            "{\"key\":\"red\",\"topPercent\":100}]";
    private static final String DEF_RECALC_CRON = "0 3 * * *";
    private static final String DEF_TIEBREAK = "[\"total\",\"recentAC\",\"uid\"]";
    private static final String DEF_NOTE =
            "OJ 积分 = 题目分 + 比赛分 + 行为分 − 违规扣分。题目分按难度加权："
                    + "只统计近一年内首次 AC 的题目，同题只算一次；难度越高单题收益越大，"
                    + "同一难度超过一定数量后按对数递减（不封顶）。做高难度的题收益远大于刷简单题。"
                    + "展示值按对数映射（永不封顶、有上限保护），段位按全站百分位动态划分，永远保持稀缺性。";

    private final SystemSettingMapper settingMapper;
    private final ObjectMapper objectMapper;

    public OjRatingSettings(SystemSettingMapper settingMapper, ObjectMapper objectMapper) {
        this.settingMapper = settingMapper;
        this.objectMapper = objectMapper;
    }

    /** 运行期配置快照。 */
    public record Cfg(boolean enabled,
                      int windowDays,
                      double weightBase,
                      double weightRatio,
                      Map<Integer, Double> weightOverrides,
                      int thresholdDefault,
                      Map<Integer, Integer> thresholdPerDifficulty,
                      int thresholdNull,
                      double alpha,
                      double nullDifficultyWeight,
                      boolean contestEnabled,
                      double contestK,
                      int contestBase,
                      boolean behaviorEnabled,
                      double behaviorK,
                      int behaviorCapDays,
                      boolean violationEnabled,
                      Map<String, Double> violationPenalties,
                      double violationDecayPerMonth,
                      double displayScale,
                      int displayDecimals,
                      String displayMode,
                      double displayMax,
                      double displayTRef,
                      double displayRefRatio,
                      double displayGamma,
                      double displayLogBase,
                      double displayLogK,
                      double displayLogMax,
                      String tierMode,
                      List<Tier> tierThresholds,
                      List<PercentileTier> tierPercentiles,
                      String recalcCron,
                      String note) {

        /** 固定分档：key 颜色键，max 该档展示值上限（含）。 */
        public record Tier(String key, int max) {
        }

        /** 百分位档位：key 颜色键，topPercent 前百分之多少（0~100，如 3 = 前 3%）。 */
        public record PercentileTier(String key, double topPercent) {
        }

        /** 难度权重 W[d]；d 为 null 时走未评定权重。 */
        public double weightOf(Integer d) {
            if (d == null) {
                int k = NULL_DIFFICULTY;
                Double ov = weightOverrides.get(k);
                return ov != null ? ov : nullDifficultyWeight;
            }
            Double ov = weightOverrides.get(d);
            if (ov != null) {
                return ov;
            }
            return Math.round(weightBase * Math.pow(weightRatio, d));
        }

        /** 线性阈值 N[d]；d 为 null 时走未评定阈值。 */
        public int thresholdOf(Integer d) {
            if (d == null) {
                return thresholdNull;
            }
            Integer t = thresholdPerDifficulty.get(d);
            return t != null ? t : thresholdDefault;
        }

        /**
         * 展示值：
         * log 模式（默认）= k × ln(1 + total/base)，永不封顶、有上限保护；
         * curve 模式 = 把不封顶总分映射到 [0, displayMax]（永不超上限）；
         * linear 模式 = 旧行为 round(total × scale)。
         */
        public long displayOf(double total) {
            if (total <= 0) {
                return 0L;
            }
            String mode = displayMode == null ? "" : displayMode.toLowerCase();
            if ("linear".equals(mode)) {
                return Math.max(0L, Math.round(total * displayScale));
            }
            if ("curve".equals(mode)) {
                double v = OjRatingFormula.displayCurve(total, displayMax, displayTRef, displayRefRatio, displayGamma);
                return Math.round(Math.min(displayMax, Math.max(0.0, v)));
            }
            // log 模式（默认）
            double v = OjRatingFormula.displayLog(total, displayLogBase, displayLogK, displayLogMax);
            return Math.round(Math.max(0.0, v));
        }

        /**
         * 段位：percentile 模式根据百分位（0~100，越小越靠前）匹配档位；
         * fixed 模式根据展示值匹配档位（旧逻辑）。
         */
        public String tierOf(Long display, Double percentile) {
            if ("fixed".equalsIgnoreCase(tierMode)) {
                return tierOfFixed(display);
            }
            return tierOfPercentile(percentile);
        }

        /** 仅展示值驱动的段位（旧逻辑兼容；列表 / 排名接口可能只传 display）。 */
        public String tierOf(Long display) {
            if ("fixed".equalsIgnoreCase(tierMode)) {
                return tierOfFixed(display);
            }
            // percentile 模式下如果没有百分位信息，返回 null（调用方应传 percentile）
            return null;
        }

        private String tierOfFixed(Long display) {
            if (tierThresholds == null || tierThresholds.isEmpty()) {
                return null;
            }
            long v = display == null ? 0L : Math.max(0L, display);
            for (Tier t : tierThresholds) {
                if (v <= t.max()) {
                    return t.key();
                }
            }
            return tierThresholds.get(tierThresholds.size() - 1).key();
        }

        /**
         * 百分位模式段位匹配。
         * @param percentile 百分位（0~100，越小越靠前，0 = 第 1 名）
         */
        private String tierOfPercentile(Double percentile) {
            if (tierPercentiles == null || tierPercentiles.isEmpty()) {
                return null;
            }
            if (percentile == null) {
                return null;
            }
            double p = Math.max(0.0, Math.min(100.0, percentile));
            for (PercentileTier t : tierPercentiles) {
                if (p <= t.topPercent()) {
                    return t.key();
                }
            }
            // 兜底：最后一档
            return tierPercentiles.get(tierPercentiles.size() - 1).key();
        }
    }

    /** 读取当前生效配置（含默认值兜底）。 */
    public Cfg load() {
        return new Cfg(
                parseBool(raw(KEY_ENABLED), DEF_ENABLED),
                parseInt(raw(KEY_WINDOW_DAYS), DEF_WINDOW_DAYS, 1, 36500),
                parseDouble(raw(KEY_WEIGHT_BASE), DEF_WEIGHT_BASE, 0, 1_000_000),
                parseDouble(raw(KEY_WEIGHT_RATIO), DEF_WEIGHT_RATIO, 1.0, 10.0),
                parseIntDoubleMap(raw(KEY_WEIGHT_OVERRIDES), DEF_WEIGHT_OVERRIDES),
                parseInt(raw(KEY_THRESHOLD_DEFAULT), DEF_THRESHOLD_DEFAULT, 1, 1_000_000),
                parseIntMap(raw(KEY_THRESHOLD_PER_DIFFICULTY), DEF_THRESHOLD_PER_DIFFICULTY),
                parseInt(raw(KEY_THRESHOLD_NULL), DEF_THRESHOLD_NULL, 1, 1_000_000),
                parseDouble(raw(KEY_ALPHA), DEF_ALPHA, 0, 100),
                parseDouble(raw(KEY_NULL_WEIGHT), DEF_NULL_WEIGHT, 0, 1_000_000),
                parseBool(raw(KEY_CONTEST_ENABLED), DEF_CONTEST_ENABLED),
                parseDouble(raw(KEY_CONTEST_K), DEF_CONTEST_K, 0, 1_000_000),
                parseInt(raw(KEY_CONTEST_BASE), DEF_CONTEST_BASE, 0, 1_000_000),
                parseBool(raw(KEY_BEHAVIOR_ENABLED), DEF_BEHAVIOR_ENABLED),
                parseDouble(raw(KEY_BEHAVIOR_K), DEF_BEHAVIOR_K, 0, 1_000_000),
                parseInt(raw(KEY_BEHAVIOR_CAP_DAYS), DEF_BEHAVIOR_CAP_DAYS, 0, 100000),
                parseBool(raw(KEY_VIOLATION_ENABLED), DEF_VIOLATION_ENABLED),
                parseStringDoubleMap(raw(KEY_VIOLATION_PENALTIES), DEF_VIOLATION_PENALTIES),
                parseDouble(raw(KEY_VIOLATION_DECAY), DEF_VIOLATION_DECAY, 0.0, 1.0),
                parseDouble(raw(KEY_DISPLAY_SCALE), DEF_DISPLAY_SCALE, 0, 1_000_000),
                parseInt(raw(KEY_DISPLAY_DECIMALS), DEF_DISPLAY_DECIMALS, 0, 6),
                parseDisplayMode(raw(KEY_DISPLAY_MODE)),
                parseDouble(raw(KEY_DISPLAY_MAX), DEF_DISPLAY_MAX, 1, 1_000_000),
                parseDouble(raw(KEY_DISPLAY_TREF), DEF_DISPLAY_TREF, 1, 1_000_000_000),
                parseDouble(raw(KEY_DISPLAY_REFRATIO), DEF_DISPLAY_REFRATIO, 0.01, 0.999),
                parseDouble(raw(KEY_DISPLAY_GAMMA), DEF_DISPLAY_GAMMA, 0.1, 100),
                parseDouble(raw(KEY_DISPLAY_LOG_BASE), DEF_DISPLAY_LOG_BASE, 1, 1_000_000),
                parseDouble(raw(KEY_DISPLAY_LOG_K), DEF_DISPLAY_LOG_K, 1, 1_000_000),
                parseDouble(raw(KEY_DISPLAY_LOG_MAX), DEF_DISPLAY_LOG_MAX, 1, 1_000_000),
                parseTierMode(raw(KEY_TIER_MODE)),
                parseTiers(raw(KEY_TIER_THRESHOLDS), DEF_TIER_THRESHOLDS),
                parsePercentileTiers(raw(KEY_TIER_PERCENTILES), DEF_TIER_PERCENTILES),
                raw(KEY_RECALC_CRON) == null || raw(KEY_RECALC_CRON).isBlank() ? DEF_RECALC_CRON : raw(KEY_RECALC_CRON).trim(),
                defNote(raw(KEY_NOTE)));
    }

    /** 管理端读取全部配置（字符串形式，便于表单回显；含默认值）。 */
    public Map<String, String> readAll() {
        Cfg c = load();
        Map<String, String> m = new LinkedHashMap<>();
        m.put(KEY_ENABLED, String.valueOf(c.enabled()));
        m.put(KEY_WINDOW_DAYS, String.valueOf(c.windowDays()));
        m.put(KEY_WEIGHT_BASE, trimNum(c.weightBase()));
        m.put(KEY_WEIGHT_RATIO, trimNum(c.weightRatio()));
        m.put(KEY_WEIGHT_OVERRIDES, rawOr(KEY_WEIGHT_OVERRIDES, DEF_WEIGHT_OVERRIDES));
        m.put(KEY_THRESHOLD_DEFAULT, String.valueOf(c.thresholdDefault()));
        m.put(KEY_THRESHOLD_PER_DIFFICULTY, rawOr(KEY_THRESHOLD_PER_DIFFICULTY, DEF_THRESHOLD_PER_DIFFICULTY));
        m.put(KEY_THRESHOLD_NULL, String.valueOf(c.thresholdNull()));
        m.put(KEY_ALPHA, trimNum(c.alpha()));
        m.put(KEY_NULL_WEIGHT, trimNum(c.nullDifficultyWeight()));
        m.put(KEY_CONTEST_ENABLED, String.valueOf(c.contestEnabled()));
        m.put(KEY_CONTEST_K, trimNum(c.contestK()));
        m.put(KEY_CONTEST_BASE, String.valueOf(c.contestBase()));
        m.put(KEY_BEHAVIOR_ENABLED, String.valueOf(c.behaviorEnabled()));
        m.put(KEY_BEHAVIOR_K, trimNum(c.behaviorK()));
        m.put(KEY_BEHAVIOR_CAP_DAYS, String.valueOf(c.behaviorCapDays()));
        m.put(KEY_VIOLATION_ENABLED, String.valueOf(c.violationEnabled()));
        m.put(KEY_VIOLATION_PENALTIES, rawOr(KEY_VIOLATION_PENALTIES, DEF_VIOLATION_PENALTIES));
        m.put(KEY_VIOLATION_DECAY, trimNum(c.violationDecayPerMonth()));
        m.put(KEY_DISPLAY_MODE, c.displayMode());
        m.put(KEY_DISPLAY_MAX, trimNum(c.displayMax()));
        m.put(KEY_DISPLAY_TREF, trimNum(c.displayTRef()));
        m.put(KEY_DISPLAY_REFRATIO, trimNum(c.displayRefRatio()));
        m.put(KEY_DISPLAY_GAMMA, trimNum(c.displayGamma()));
        m.put(KEY_DISPLAY_LOG_BASE, trimNum(c.displayLogBase()));
        m.put(KEY_DISPLAY_LOG_K, trimNum(c.displayLogK()));
        m.put(KEY_DISPLAY_LOG_MAX, trimNum(c.displayLogMax()));
        m.put(KEY_DISPLAY_SCALE, trimNum(c.displayScale()));
        m.put(KEY_DISPLAY_DECIMALS, String.valueOf(c.displayDecimals()));
        m.put(KEY_TIER_MODE, c.tierMode());
        m.put(KEY_TIER_THRESHOLDS, rawOr(KEY_TIER_THRESHOLDS, DEF_TIER_THRESHOLDS));
        m.put(KEY_TIER_PERCENTILES, rawOr(KEY_TIER_PERCENTILES, DEF_TIER_PERCENTILES));
        m.put(KEY_RECALC_CRON, c.recalcCron());
        m.put(KEY_TIEBREAK, rawOr(KEY_TIEBREAK, DEF_TIEBREAK));
        m.put(KEY_NOTE, c.note());
        return m;
    }

    /** 管理端写入（权限 system.setting）；仅接受本模块键，非法值 400。 */
    @Audit(action = "rating.settings.update", targetType = "setting")
    @Transactional
    public Map<String, String> update(Map<String, String> updates) {
        PermissionService.require(PermKeys.SYSTEM_SETTING, "无权限修改 OJ 积分配置");
        if (updates == null || updates.isEmpty()) {
            throw new IllegalArgumentException("没有要保存的配置项");
        }
        Map<String, String> norm = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String k = e.getKey();
            String v = e.getValue() == null ? "" : e.getValue().trim();
            switch (k) {
                case KEY_ENABLED, KEY_CONTEST_ENABLED, KEY_BEHAVIOR_ENABLED, KEY_VIOLATION_ENABLED -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case KEY_WINDOW_DAYS -> norm.put(k, String.valueOf(requireInt(k, v, 1, 36500)));
                case KEY_WEIGHT_BASE -> norm.put(k, String.valueOf(requireDouble(k, v, 0, 1_000_000)));
                case KEY_WEIGHT_RATIO -> norm.put(k, String.valueOf(requireDouble(k, v, 1.0, 10.0)));
                case KEY_WEIGHT_OVERRIDES -> {
                    requireJson(k, v);
                    norm.put(k, v);
                }
                case KEY_THRESHOLD_DEFAULT -> norm.put(k, String.valueOf(requireInt(k, v, 1, 1_000_000)));
                case KEY_THRESHOLD_PER_DIFFICULTY -> {
                    requireJson(k, v);
                    norm.put(k, v);
                }
                case KEY_THRESHOLD_NULL -> norm.put(k, String.valueOf(requireInt(k, v, 1, 1_000_000)));
                case KEY_ALPHA -> norm.put(k, String.valueOf(requireDouble(k, v, 0, 100)));
                case KEY_NULL_WEIGHT -> norm.put(k, String.valueOf(requireDouble(k, v, 0, 1_000_000)));
                case KEY_CONTEST_K -> norm.put(k, String.valueOf(requireDouble(k, v, 0, 1_000_000)));
                case KEY_CONTEST_BASE -> norm.put(k, String.valueOf(requireInt(k, v, 0, 1_000_000)));
                case KEY_BEHAVIOR_K -> norm.put(k, String.valueOf(requireDouble(k, v, 0, 1_000_000)));
                case KEY_BEHAVIOR_CAP_DAYS -> norm.put(k, String.valueOf(requireInt(k, v, 0, 100000)));
                case KEY_VIOLATION_PENALTIES -> {
                    requireJson(k, v);
                    norm.put(k, v);
                }
                case KEY_VIOLATION_DECAY -> norm.put(k, String.valueOf(requireDouble(k, v, 0.0, 1.0)));
                case KEY_DISPLAY_MODE -> {
                    String lm = v.toLowerCase();
                    if (!"curve".equals(lm) && !"linear".equals(lm) && !"log".equals(lm)) {
                        throw new IllegalArgumentException(k + " 只能是 log / curve / linear");
                    }
                    norm.put(k, lm);
                }
                case KEY_DISPLAY_MAX -> norm.put(k, String.valueOf(requireDouble(k, v, 1, 1_000_000)));
                case KEY_DISPLAY_TREF -> norm.put(k, String.valueOf(requireDouble(k, v, 1, 1_000_000_000)));
                case KEY_DISPLAY_REFRATIO -> norm.put(k, String.valueOf(requireDouble(k, v, 0.01, 0.999)));
                case KEY_DISPLAY_GAMMA -> norm.put(k, String.valueOf(requireDouble(k, v, 0.1, 100)));
                case KEY_DISPLAY_LOG_BASE -> norm.put(k, String.valueOf(requireDouble(k, v, 1, 1_000_000)));
                case KEY_DISPLAY_LOG_K -> norm.put(k, String.valueOf(requireDouble(k, v, 1, 1_000_000)));
                case KEY_DISPLAY_LOG_MAX -> norm.put(k, String.valueOf(requireDouble(k, v, 1, 1_000_000)));
                case KEY_DISPLAY_SCALE -> norm.put(k, String.valueOf(requireDouble(k, v, 0, 1_000_000)));
                case KEY_DISPLAY_DECIMALS -> norm.put(k, String.valueOf(requireInt(k, v, 0, 6)));
                case KEY_TIER_MODE -> {
                    String tm = v.toLowerCase();
                    if (!"percentile".equals(tm) && !"fixed".equals(tm)) {
                        throw new IllegalArgumentException(k + " 只能是 percentile / fixed");
                    }
                    norm.put(k, tm);
                }
                case KEY_TIER_THRESHOLDS -> {
                    requireTiers(k, v);
                    norm.put(k, v);
                }
                case KEY_TIER_PERCENTILES -> {
                    requirePercentileTiers(k, v);
                    norm.put(k, v);
                }
                case KEY_RECALC_CRON -> {
                    if (v.isBlank() || v.length() > 64) {
                        throw new IllegalArgumentException("recalc.cron 不能为空且不超过 64 字符");
                    }
                    norm.put(k, v);
                }
                case KEY_TIEBREAK -> {
                    requireJson(k, v);
                    norm.put(k, v);
                }
                case KEY_NOTE -> {
                    if (v.length() > 1000) {
                        throw new IllegalArgumentException("note 不超过 1000 字符");
                    }
                    norm.put(k, v);
                }
                default -> throw new IllegalArgumentException("不允许的配置项: " + k);
            }
        }
        Map<String, String> before = new LinkedHashMap<>();
        for (String k : norm.keySet()) {
            before.put(k, raw(k));
        }
        AuditContext.before(before);
        for (Map.Entry<String, String> e : norm.entrySet()) {
            SystemSetting row = settingMapper.selectById(e.getKey());
            if (row == null) {
                row = new SystemSetting();
                row.setKey(e.getKey());
                row.setValue(e.getValue());
                settingMapper.insert(row);
            } else {
                row.setValue(e.getValue());
                row.setUpdatedAt(OffsetDateTime.now());
                settingMapper.updateById(row);
            }
        }
        return readAll();
    }

    // ------------------------------------------------------------------
    // 内部读取 / 解析（fail-open：坏值回退默认）
    // ------------------------------------------------------------------

    private String raw(String key) {
        SystemSetting row = settingMapper.selectById(key);
        return row == null ? null : row.getValue();
    }

    private String rawOr(String key, String def) {
        String v = raw(key);
        return (v == null || v.isBlank()) ? def : v;
    }

    private String defNote(String v) {
        return (v == null || v.isBlank()) ? DEF_NOTE : v;
    }

    private static String trimNum(double d) {
        if (d == Math.rint(d)) {
            return String.valueOf((long) d);
        }
        return String.valueOf(d);
    }

    private boolean isBool(String v) {
        return "true".equalsIgnoreCase(v) || "false".equalsIgnoreCase(v)
                || "1".equals(v) || "0".equals(v) || "on".equalsIgnoreCase(v) || "off".equalsIgnoreCase(v);
    }

    private boolean parseBool(String v, boolean def) {
        if (v == null || v.isBlank()) {
            return def;
        }
        String t = v.trim();
        if ("true".equalsIgnoreCase(t) || "1".equals(t) || "on".equalsIgnoreCase(t) || "yes".equalsIgnoreCase(t)) {
            return true;
        }
        if ("false".equalsIgnoreCase(t) || "0".equals(t) || "off".equalsIgnoreCase(t) || "no".equalsIgnoreCase(t)) {
            return false;
        }
        return def;
    }

    private int parseInt(String v, int def, int min, int max) {
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            int x = Integer.parseInt(v.trim());
            return (x < min || x > max) ? def : x;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private double parseDouble(String v, double def, double min, double max) {
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            double x = Double.parseDouble(v.trim());
            return (x < min || x > max || Double.isNaN(x)) ? def : x;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private int requireInt(String k, String v, int min, int max) {
        try {
            int x = Integer.parseInt(v);
            if (x < min || x > max) {
                throw new IllegalArgumentException(k + " 超出范围 [" + min + ", " + max + "]");
            }
            return x;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(k + " 必须为整数");
        }
    }

    private double requireDouble(String k, String v, double min, double max) {
        try {
            double x = Double.parseDouble(v);
            if (x < min || x > max || Double.isNaN(x)) {
                throw new IllegalArgumentException(k + " 超出范围 [" + min + ", " + max + "]");
            }
            return x;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(k + " 必须为数字");
        }
    }

    private void requireJson(String k, String v) {
        if (v.isBlank()) {
            throw new IllegalArgumentException(k + " 不能为空");
        }
        try {
            objectMapper.readTree(v);
        } catch (Exception e) {
            throw new IllegalArgumentException(k + " 必须是合法 JSON");
        }
    }

    /** 形如 {"1":15,"2":26} → Map<Integer,Double>。 */
    private Map<Integer, Double> parseIntDoubleMap(String v, String def) {
        Map<Integer, Double> out = new LinkedHashMap<>();
        String src = (v == null || v.isBlank()) ? def : v;
        try {
            Map<String, Object> raw = objectMapper.readValue(src, new TypeReference<>() {
            });
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                double d = Double.parseDouble(String.valueOf(e.getValue()));
                out.put(Integer.parseInt(e.getKey().trim()), d);
            }
        } catch (Exception ignored) {
            // 配置损坏 → 空表（weightOf 会走 base/ratio 生成）
        }
        return out;
    }

    /** 形如 {"1":40} → Map<Integer,Integer>。 */
    private Map<Integer, Integer> parseIntMap(String v, String def) {
        Map<Integer, Integer> out = new LinkedHashMap<>();
        String src = (v == null || v.isBlank()) ? def : v;
        try {
            Map<String, Object> raw = objectMapper.readValue(src, new TypeReference<>() {
            });
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                out.put(Integer.parseInt(e.getKey().trim()), (int) Math.round(Double.parseDouble(String.valueOf(e.getValue()))));
            }
        } catch (Exception ignored) {
            // 坏值 → 空表（thresholdOf 回退 default）
        }
        return out;
    }

    /** 形如 {"mute":50} → Map<String,Double>。 */
    private Map<String, Double> parseStringDoubleMap(String v, String def) {
        Map<String, Double> out = new LinkedHashMap<>();
        String src = (v == null || v.isBlank()) ? def : v;
        try {
            Map<String, Object> raw = objectMapper.readValue(src, new TypeReference<>() {
            });
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                out.put(e.getKey(), Double.parseDouble(String.valueOf(e.getValue())));
            }
        } catch (Exception ignored) {
            // 坏值 → 空表
        }
        return out;
    }

    /** 便捷：取罚分值（缺省 0）。 */
    public static double penalty(Map<String, Double> penalties, String key) {
        Double v = penalties.get(key);
        return v == null ? 0.0 : v;
    }

    /** 展示模式解析（非法值回退 log）。 */
    private String parseDisplayMode(String v) {
        if (v == null || v.isBlank()) {
            return DEF_DISPLAY_MODE;
        }
        String t = v.trim().toLowerCase();
        return ("linear".equals(t) || "curve".equals(t) || "log".equals(t)) ? t : DEF_DISPLAY_MODE;
    }

    /** 段位模式解析（非法值回退 percentile）。 */
    private String parseTierMode(String v) {
        if (v == null || v.isBlank()) {
            return DEF_TIER_MODE;
        }
        String t = v.trim().toLowerCase();
        return ("percentile".equals(t) || "fixed".equals(t)) ? t : DEF_TIER_MODE;
    }

    /** 解析固定分档阈值：形如 [{"key":"red","max":99}, ...]。坏值回退默认。 */
    private List<Cfg.Tier> parseTiers(String v, String def) {
        String src = (v == null || v.isBlank()) ? def : v;
        List<Cfg.Tier> out = new ArrayList<>();
        try {
            List<Map<String, Object>> raw = objectMapper.readValue(src, new TypeReference<>() {
            });
            for (Map<String, Object> e : raw) {
                Object key = e.get("key");
                Object max = e.get("max");
                if (key == null || max == null) {
                    continue;
                }
                out.add(new Cfg.Tier(String.valueOf(key), (int) Math.round(Double.parseDouble(String.valueOf(max)))));
            }
        } catch (Exception ignored) {
            // 坏值 → 空表（tierOf 返回 null）
        }
        return out;
    }

    /** 解析百分位档位：形如 [{"key":"black","topPercent":3}, ...]。坏值回退默认。 */
    private List<Cfg.PercentileTier> parsePercentileTiers(String v, String def) {
        String src = (v == null || v.isBlank()) ? def : v;
        List<Cfg.PercentileTier> out = new ArrayList<>();
        try {
            List<Map<String, Object>> raw = objectMapper.readValue(src, new TypeReference<>() {
            });
            for (Map<String, Object> e : raw) {
                Object key = e.get("key");
                Object top = e.get("topPercent");
                if (key == null || top == null) {
                    continue;
                }
                out.add(new Cfg.PercentileTier(String.valueOf(key),
                        Double.parseDouble(String.valueOf(top))));
            }
        } catch (Exception ignored) {
            // 坏值 → 空表
        }
        return out;
    }

    /** 校验固定分档阈值（非空 JSON 数组，每项含 key/max）。 */
    private void requireTiers(String k, String v) {
        if (v.isBlank()) {
            throw new IllegalArgumentException(k + " 不能为空");
        }
        try {
            List<Map<String, Object>> raw = objectMapper.readValue(v, new TypeReference<>() {
            });
            if (raw.isEmpty()) {
                throw new IllegalArgumentException(k + " 至少一档");
            }
            int last = -1;
            for (Map<String, Object> e : raw) {
                if (e.get("key") == null || e.get("max") == null) {
                    throw new IllegalArgumentException(k + " 每项必须含 key 与 max");
                }
                int mx = (int) Math.round(Double.parseDouble(String.valueOf(e.get("max"))));
                if (mx <= last) {
                    throw new IllegalArgumentException(k + " 的 max 必须严格递增");
                }
                last = mx;
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(k + " 必须是合法 JSON 数组");
        }
    }

    /** 校验百分位档位（非空 JSON 数组，每项含 key/topPercent，topPercent 严格递增到 100）。 */
    private void requirePercentileTiers(String k, String v) {
        if (v.isBlank()) {
            throw new IllegalArgumentException(k + " 不能为空");
        }
        try {
            List<Map<String, Object>> raw = objectMapper.readValue(v, new TypeReference<>() {
            });
            if (raw.isEmpty()) {
                throw new IllegalArgumentException(k + " 至少一档");
            }
            double last = -1;
            for (Map<String, Object> e : raw) {
                if (e.get("key") == null || e.get("topPercent") == null) {
                    throw new IllegalArgumentException(k + " 每项必须含 key 与 topPercent");
                }
                double tp = Double.parseDouble(String.valueOf(e.get("topPercent")));
                if (tp <= last || tp < 0 || tp > 100) {
                    throw new IllegalArgumentException(k + " 的 topPercent 必须在 (0, 100] 内且严格递增");
                }
                last = tp;
            }
            // 最后一档必须兜底到 100%
            if (last < 100) {
                throw new IllegalArgumentException(k + " 最后一档的 topPercent 必须为 100（兜底）");
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException(k + " 必须是合法 JSON 数组");
        }
    }

    /** 默认配置（不读 DB；供单测 / 预览复用）。 */
    public static Cfg defaults() {
        ObjectMapper om = new ObjectMapper();
        OjRatingSettings s = new OjRatingSettings(null, om);
        return new Cfg(DEF_ENABLED, DEF_WINDOW_DAYS, DEF_WEIGHT_BASE, DEF_WEIGHT_RATIO,
                s.parseIntDoubleMap(null, DEF_WEIGHT_OVERRIDES), DEF_THRESHOLD_DEFAULT,
                s.parseIntMap(null, DEF_THRESHOLD_PER_DIFFICULTY), DEF_THRESHOLD_NULL, DEF_ALPHA,
                DEF_NULL_WEIGHT, DEF_CONTEST_ENABLED, DEF_CONTEST_K, DEF_CONTEST_BASE,
                DEF_BEHAVIOR_ENABLED, DEF_BEHAVIOR_K, DEF_BEHAVIOR_CAP_DAYS, DEF_VIOLATION_ENABLED,
                s.parseStringDoubleMap(null, DEF_VIOLATION_PENALTIES), DEF_VIOLATION_DECAY,
                DEF_DISPLAY_SCALE, DEF_DISPLAY_DECIMALS, DEF_DISPLAY_MODE, DEF_DISPLAY_MAX,
                DEF_DISPLAY_TREF, DEF_DISPLAY_REFRATIO, DEF_DISPLAY_GAMMA,
                DEF_DISPLAY_LOG_BASE, DEF_DISPLAY_LOG_K, DEF_DISPLAY_LOG_MAX,
                DEF_TIER_MODE,
                s.parseTiers(null, DEF_TIER_THRESHOLDS),
                s.parsePercentileTiers(null, DEF_TIER_PERCENTILES),
                DEF_RECALC_CRON, DEF_NOTE);
    }

    /** 供外部（服务）复用：默认权重表键位。 */
    public static List<String> tiebreakDefaults() {
        return List.of("total", "recentAC", "uid");
    }
}
