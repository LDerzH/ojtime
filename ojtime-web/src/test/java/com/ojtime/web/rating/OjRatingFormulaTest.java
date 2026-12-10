package com.ojtime.web.rating;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OJ 积分公式单测（纯函数）：权重表 / 边际递减 / 窗口聚合口径 / 防刷 / 曲线展示 / 分档。
 *
 * <p>对照权威验算：{@code OJ积分-验算结果.txt}（★最终推荐）。</p>
 */
class OjRatingFormulaTest {

    private static List<OjRatingSettings.Cfg.Tier> tiers() {
        return List.of(
                new OjRatingSettings.Cfg.Tier("red", 99),
                new OjRatingSettings.Cfg.Tier("orange", 199),
                new OjRatingSettings.Cfg.Tier("yellow", 299),
                new OjRatingSettings.Cfg.Tier("green", 399),
                new OjRatingSettings.Cfg.Tier("cyan", 549),
                new OjRatingSettings.Cfg.Tier("blue", 699),
                new OjRatingSettings.Cfg.Tier("purple", 849),
                new OjRatingSettings.Cfg.Tier("black", 1000));
    }

    private static List<OjRatingSettings.Cfg.PercentileTier> percentileTiers() {
        return List.of(
                new OjRatingSettings.Cfg.PercentileTier("black", 3),
                new OjRatingSettings.Cfg.PercentileTier("purple", 10),
                new OjRatingSettings.Cfg.PercentileTier("blue", 25),
                new OjRatingSettings.Cfg.PercentileTier("cyan", 45),
                new OjRatingSettings.Cfg.PercentileTier("green", 65),
                new OjRatingSettings.Cfg.PercentileTier("yellow", 80),
                new OjRatingSettings.Cfg.PercentileTier("orange", 92),
                new OjRatingSettings.Cfg.PercentileTier("red", 100));
    }

    /** 构造最终推荐配置（默认权重 / 阈值 / α=1 / 曲线展示）。 */
    private static OjRatingSettings.Cfg cfg(double scale) {
        Map<Integer, Double> w = Map.ofEntries(Map.entry(0, 8d), Map.entry(1, 15d), Map.entry(2, 26d),
                Map.entry(3, 47d), Map.entry(4, 85d), Map.entry(5, 150d), Map.entry(6, 270d),
                Map.entry(7, 490d), Map.entry(8, 880d), Map.entry(9, 1580d), Map.entry(10, 2850d));
        Map<Integer, Integer> n = Map.ofEntries(Map.entry(0, 15), Map.entry(1, 40), Map.entry(2, 30),
                Map.entry(3, 30), Map.entry(4, 25), Map.entry(5, 25), Map.entry(6, 25),
                Map.entry(7, 20), Map.entry(8, 15), Map.entry(9, 10), Map.entry(10, 6));
        return new OjRatingSettings.Cfg(true, 365, 8d, 1.8d, w, 25, n, 40, 1.0d, 15d,
                true, 5d, 1200, false, 5d, 100, false, Map.of(), 0.9d, scale, 0,
                "curve", 1000d, 3000d, 0.95d, 2.0d, 65d, 230d, 9999d,
                "fixed", tiers(), percentileTiers(), "0 3 * * *", "n");
    }

    private static double problem(OjRatingSettings.Cfg c, Map<Integer, Long> counts) {
        double s = 0;
        for (Map.Entry<Integer, Long> e : counts.entrySet()) {
            Integer d = e.getKey() == -1 ? null : e.getKey();
            s += OjRatingFormula.difficultyScore(c.weightOf(d), e.getValue(), c.thresholdOf(d), c.alpha());
        }
        return s;
    }

    // ---------------- 权重表 ----------------

    @Test
    void 权重表与设计稿一致() {
        OjRatingSettings.Cfg c = cfg(1);
        assertEquals(8d, c.weightOf(0));
        assertEquals(15d, c.weightOf(1));
        assertEquals(26d, c.weightOf(2));
        assertEquals(47d, c.weightOf(3));
        assertEquals(85d, c.weightOf(4));
        assertEquals(150d, c.weightOf(5));
        assertEquals(270d, c.weightOf(6));
        assertEquals(490d, c.weightOf(7));
        assertEquals(880d, c.weightOf(8));
        assertEquals(1580d, c.weightOf(9));
        assertEquals(2850d, c.weightOf(10));
        // 未评定难度 = W[1]
        assertEquals(15d, c.weightOf(null));
    }

    @Test
    void 阈值表与设计稿一致() {
        OjRatingSettings.Cfg c = cfg(1);
        assertEquals(15, c.thresholdOf(0));
        assertEquals(40, c.thresholdOf(1));
        assertEquals(30, c.thresholdOf(2));
        assertEquals(3, c.thresholdOf(3) - 27);
        assertEquals(20, c.thresholdOf(7));
        assertEquals(15, c.thresholdOf(8));
        assertEquals(10, c.thresholdOf(9));
        assertEquals(6, c.thresholdOf(10));
        // 未评定难度阈值 = d1 的 40
        assertEquals(40, c.thresholdOf(null));
        // 未配置难度走 default 25
        assertEquals(25, c.thresholdOf(42));
    }

    @Test
    void 权重逐级约1点8倍且严格递增() {
        OjRatingSettings.Cfg c = cfg(1);
        for (int d = 0; d < 10; d++) {
            assertTrue(c.weightOf(d + 1) > c.weightOf(d), "d" + (d + 1) + " 权重应大于 d" + d);
        }
        // d9 单题 ≈ d1 的 100 倍量级
        assertTrue(c.weightOf(9) / c.weightOf(1) > 100);
    }

    // ---------------- 边际递减（不封顶） ----------------

    @Test
    void 边际递减连续且公式正确() {
        // n ≤ N：F(n)=n
        assertEquals(40d, OjRatingFormula.marginal(40, 40, 1.0), 1e-9);
        assertEquals(20d, OjRatingFormula.marginal(20, 40, 1.0), 1e-9);
        // n > N：F(n)=N*(1+ln(n/N))
        double expect80 = 40 * (1 + Math.log(2.0));
        assertEquals(expect80, OjRatingFormula.marginal(80, 40, 1.0), 1e-9);
        // 严格递增（永不封顶）
        double prev = 0;
        for (int n = 1; n <= 5000; n += 37) {
            double f = OjRatingFormula.marginal(n, 40, 1.0);
            assertTrue(f > prev, "F 必须严格递增 n=" + n);
            prev = f;
        }
    }

    @Test
    void 与验算结果关键点吻合() {
        OjRatingSettings.Cfg c = cfg(1);
        // d1: W=15,N=40 → n=80 ⇒ 15*40*(1+ln2) ≈ 1015.88
        assertEquals(1015.9, OjRatingFormula.difficultyScore(15, 80, 40, 1.0), 0.5);
        // d1: n=1000 ⇒ ≈ 2531.3
        assertEquals(2531.3, OjRatingFormula.difficultyScore(15, 1000, 40, 1.0), 1.0);
        // d7: n=10 ⇒ 4900（10 道 d7 满分线性）
        assertEquals(4900.0, OjRatingFormula.difficultyScore(490, 10, 20, 1.0), 1e-9);
        // 经 Cfg 走一遍，确认权重/阈值取值正确
        assertEquals(1015.9, problem(c, Map.of(1, 80L)), 0.5);
    }

    // ---------------- 硬指标：防刷题 ----------------

    @Test
    void 刷水题打不过做难题_1000道d1_小于_10道d7() {
        OjRatingSettings.Cfg c = cfg(1);
        double farm = problem(c, Map.of(1, 1000L));   // 刷 1000 道红题
        double real = problem(c, Map.of(7, 10L));     // 认真做 10 道 d7
        assertTrue(farm < real, "刷 1000 道 d1(" + farm + ") 必须小于 10 道 d7(" + real + ")");
    }

    @Test
    void 刷水题打不过做难题_100道d1_小于_10道d7() {
        OjRatingSettings.Cfg c = cfg(1);
        double farm = problem(c, Map.of(1, 100L));
        double real = problem(c, Map.of(7, 10L));
        assertTrue(farm < real, "刷 100 道 d1(" + farm + ") 必须小于 10 道 d7(" + real + ")");
    }

    @Test
    void 水题海被压在低区间() {
        OjRatingSettings.Cfg c = cfg(1);
        assertTrue(problem(c, Map.of(0, 1000L, 1, 1000L)) < 3200,
                "2000 道水题应被压在 ~3155 左右");
        assertTrue(problem(c, Map.of(1, 5000L)) < 3600, "5000 道 d1 仍被压在 ~3497");
    }

    // ---------------- 各分项 ----------------

    @Test
    void 比赛分折算只取超出基准部分() {
        assertEquals(1500.0, OjRatingFormula.contestScore(5, 1500, 1200), 1e-9);
        assertEquals(0.0, OjRatingFormula.contestScore(5, 1100, 1200), 1e-9);
        assertEquals(0.0, OjRatingFormula.contestScore(5, 1200, 1200), 1e-9);
    }

    @Test
    void 行为分封顶() {
        assertEquals(250.0, OjRatingFormula.behaviorScore(5, 50, 100), 1e-9);
        assertEquals(500.0, OjRatingFormula.behaviorScore(5, 999, 100), 1e-9);
        assertEquals(0.0, OjRatingFormula.behaviorScore(5, 0, 100), 1e-9);
    }

    @Test
    void 违规扣分按月衰减() {
        assertEquals(20.0, OjRatingFormula.decayedPenalty(20, 0.9, 0), 1e-9);
        assertEquals(18.0, OjRatingFormula.decayedPenalty(20, 0.9, 1), 1e-9);
        assertEquals(20 * Math.pow(0.9, 12), OjRatingFormula.decayedPenalty(20, 0.9, 12), 1e-9);
    }

    // ---------------- 曲线展示（0~1000，永不超） ----------------

    @Test
    void 曲线边界_零分为零_极大趋近上限且不超() {
        double max = 1000d;
        assertEquals(0.0, OjRatingFormula.displayCurve(0, max, 3000, 0.95, 2), 1e-9);
        assertEquals(0.0, OjRatingFormula.displayCurve(-5, max, 3000, 0.95, 2), 1e-9);
        // 参考点：total=tRef → refRatio×max
        assertEquals(950.0, OjRatingFormula.displayCurve(3000, max, 3000, 0.95, 2), 1e-6);
        // 极大分：趋近但不超上限
        double huge = OjRatingFormula.displayCurve(100_000_000, max, 3000, 0.95, 2);
        assertTrue(huge < max, "极大分必须严格小于上限，实际 " + huge);
        assertTrue(huge > 999.0, "极大分应趋近 1000，实际 " + huge);
    }

    @Test
    void 曲线严格单调递增且恒不超上限() {
        double max = 1000d;
        double prev = -1;
        for (long t = 0; t <= 200_000; t += 137) {
            double v = OjRatingFormula.displayCurve(t, max, 3000, 0.95, 2);
            assertTrue(v > prev, "展示值必须严格递增 t=" + t + " v=" + v);
            assertTrue(v <= max, "展示值不得超过上限 t=" + t + " v=" + v);
            prev = v;
        }
    }

    @Test
    void 曲线低分区近线性高分区压缩() {
        double max = 1000d;
        // 低分区：翻倍总分，展示值也接近翻倍（近线性）
        double low1 = OjRatingFormula.displayCurve(100, max, 3000, 0.95, 2);
        double low2 = OjRatingFormula.displayCurve(200, max, 3000, 0.95, 2);
        double lowRatio = low2 / low1;
        assertTrue(lowRatio > 1.5, "低分区应近线性（翻倍接近翻倍），实际比率 " + lowRatio);
        // 高分区：翻倍总分，展示值几乎不变（压缩）
        double hi1 = OjRatingFormula.displayCurve(10000, max, 3000, 0.95, 2);
        double hi2 = OjRatingFormula.displayCurve(20000, max, 3000, 0.95, 2);
        double hiRatio = hi2 / hi1;
        assertTrue(hiRatio < 1.1, "高分区应压缩，实际比率 " + hiRatio);
    }

    @Test
    void 曲线可配参数生效() {
        double a = OjRatingFormula.displayCurve(1500, 1000, 3000, 0.95, 2);
        double b = OjRatingFormula.displayCurve(1500, 1000, 1000, 0.95, 2);
        assertTrue(b > a, "tRef 越小，同一总分展示值越高");
        double c = OjRatingFormula.displayCurve(1500, 500, 3000, 0.95, 2);
        assertTrue(c <= 500, "上限可配且不被突破");
    }

    // ---------------- 分档（难度色系） ----------------

    @Test
    void 分档阈值划分正确() {
        OjRatingSettings.Cfg c = cfg(1);
        assertEquals("red", c.tierOf(0L));
        assertEquals("red", c.tierOf(99L));
        assertEquals("orange", c.tierOf(100L));
        assertEquals("orange", c.tierOf(199L));
        assertEquals("yellow", c.tierOf(200L));
        assertEquals("green", c.tierOf(399L));
        assertEquals("cyan", c.tierOf(400L));
        assertEquals("cyan", c.tierOf(549L));
        assertEquals("blue", c.tierOf(550L));
        assertEquals("purple", c.tierOf(700L));
        assertEquals("black", c.tierOf(850L));
        assertEquals("black", c.tierOf(1000L));
        // 超出上限（异常值）仍归最后一档
        assertEquals("black", c.tierOf(9999L));
    }

    @Test
    void 展示值与分档联动() {
        OjRatingSettings.Cfg c = cfg(1);
        // 默认曲线：550 → 约 626（蓝档）
        long d = c.displayOf(550);
        assertTrue(d >= 550 && d <= 699, "550 总分应落在 550~699，实际 " + d);
        assertEquals("blue", c.tierOf(d));
        // 极大总分 → 上限 1000（黑档）
        long huge = c.displayOf(50_000_000);
        assertEquals(1000L, huge);
        assertEquals("black", c.tierOf(huge));
    }

    @Test
    void 线性兼容模式仍可用() {
        OjRatingSettings.Cfg linear = new OjRatingSettings.Cfg(true, 365, 8d, 1.8d, Map.of(), 25, Map.of(), 40,
                1.0d, 15d, true, 5d, 1200, false, 5d, 100, false, Map.of(), 0.9d, 0.1, 0,
                "linear", 1000d, 3000d, 0.95d, 2.0d, 65d, 230d, 9999d,
                "fixed", tiers(), percentileTiers(), "0 3 * * *", "n");
        assertEquals(490L, linear.displayOf(4900));
        assertEquals(9701L, linear.displayOf(97007.4));
    }

    @Test
    void 展示缩放取整() {
        assertEquals(9701L, Math.round(97007.4 * 0.1));
        assertEquals(97007L, Math.round(97007.4 * 1.0));
        assertEquals(4850L, Math.round(97007.4 * 0.05));
    }
}
