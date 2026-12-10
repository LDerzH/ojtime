package com.ojtime.web.rating;

/**
 * OJ 积分核心公式（纯函数，无状态，便于单测）。
 *
 * <p>权威公式见 {@code OJ积分-公式设计.md} §3.2/§3.3：</p>
 * <pre>
 *   F(n) = n                        , n ≤ N
 *   F(n) = N × (1 + α × ln(n / N))  , n &gt; N      # 连续、可导、严格递增、永不封顶
 *   P_d  = W[d] × F(n_d)
 *   P    = Σ_d P_d
 * </pre>
 */
public final class OjRatingFormula {

    private OjRatingFormula() {
    }

    /**
     * 边际递减函数 F(n)（不封顶）。
     *
     * @param n     该难度窗口内去重题数
     * @param N     该难度线性阈值
     * @param alpha 对数压缩系数 α
     * @return 等效题数（用于乘权重）
     */
    public static double marginal(double n, int N, double alpha) {
        if (n <= 0) {
            return 0.0;
        }
        if (N <= 0) {
            return n;
        }
        if (n <= N) {
            return n;
        }
        return N * (1.0 + alpha * Math.log(n / (double) N));
    }

    /** 单难度总贡献 = W[d] × F(n)。 */
    public static double difficultyScore(double weight, long n, int threshold, double alpha) {
        return weight * marginal(n, threshold, alpha);
    }

    /** 比赛分：C = round(K_c × max(0, R − R_base))。 */
    public static double contestScore(double k, int rating, int base) {
        return Math.round(k * Math.max(0, rating - base));
    }

    /** 行为分：B = K_b × min(activeDays, capDays)。 */
    public static double behaviorScore(double k, int activeDays, int capDays) {
        if (activeDays <= 0) {
            return 0.0;
        }
        int capped = Math.min(activeDays, Math.max(0, capDays));
        return k * capped;
    }

    /** 违规扣分单次衰减：penalty × decay^monthsAgo。 */
    public static double decayedPenalty(double penalty, double decayPerMonth, long monthsAgo) {
        if (monthsAgo <= 0) {
            return penalty;
        }
        return penalty * Math.pow(decayPerMonth, monthsAgo);
    }

    // ------------------------------------------------------------------
    // 展示值曲线映射（0~max，永不超 max）
    // ------------------------------------------------------------------

    /**
     * 展示值曲线：把不封顶的总分映射到 {@code [0, max]} 的展示值（单调递增、低分区近线性、
     * 高分区压缩、上限渐近 max 且 <b>永不超 max</b>）。
     *
     * <p>采用「幂律饱和」形态（对总分先做饱和，再天然具备对数式压缩，适配 OJ 分数量级的长尾）：</p>
     * <pre>
     *   display = max × ( 1 − (1 + total / S) ^ (−γ) )
     * </pre>
     * <p>其中 S 由参考点反解，使 {@code display(tRef) = refRatio × max}：</p>
     * <pre>
     *   S = tRef / ( (1 − refRatio) ^ (−1/γ) − 1 )
     * </pre>
     * <p>性质：</p>
     * <ul>
     *   <li>严格单调递增：导数为 {@code max × γ / S × (1 + total/S)^(−γ−1) > 0}；</li>
     *   <li>低分区近线性：{@code total→0} 时 display ≈ {@code max × γ / S × total}；</li>
     *   <li>高分区压缩：幂指数衰减；</li>
     *   <li>有上界：{@code (1 + total/S)^(−γ) > 0}，故 display ∈ [0, max)，恒不超 max。</li>
     * </ul>
     *
     * @param total    总分（原始、不封顶）
     * @param max      展示上限（渐近值，如 1000）
     * @param tRef     参考总分（在默认参数下，显示值约为 refRatio×max 的总分点）
     * @param refRatio 参考点处占上限的比例（0~1，如 0.95）
     * @param gamma    曲线陡度 γ（>0；越大越早进入压缩区）
     * @return 展示值（double，调用方四舍五入）
     */
    public static double displayCurve(double total,
                                      double max,
                                      double tRef,
                                      double refRatio,
                                      double gamma) {
        if (total <= 0 || max <= 0) {
            return 0.0;
        }
        double g = (gamma <= 0 || !Double.isFinite(gamma)) ? 1.0 : gamma;
        double rr = Double.isFinite(refRatio) ? Math.min(0.9999, Math.max(0.0001, refRatio)) : 0.95;
        double t = (tRef <= 0 || !Double.isFinite(tRef)) ? 1.0 : tRef;
        // 反解 S，使 display(t) = rr × max
        double s = t / (Math.pow(1.0 - rr, -1.0 / g) - 1.0);
        if (!Double.isFinite(s) || s <= 0) {
            s = t;
        }
        double v = max * (1.0 - Math.pow(1.0 + total / s, -g));
        if (v < 0) {
            v = 0;
        }
        if (v > max) {
            v = max;
        }
        return v;
    }

    // ------------------------------------------------------------------
    // 对数展示映射（永不封顶，有上限保护）
    // ------------------------------------------------------------------

    /**
     * 对数展示值：把不封顶的总分映射为对数形态的展示值（低分区涨得快、高分区缓慢拉开、永不封顶）。
     *
     * <p>公式：</p>
     * <pre>
     *   display = k × ln(1 + total / base)
     * </pre>
     *
     * <p>特点：</p>
     * <ul>
     *   <li>严格单调递增、永不封顶（理论上）；</li>
     *   <li>低分区近线性：{@code total→0} 时 display ≈ k / base × total；</li>
     *   <li>高分区对数压缩：增长越来越慢但永不停止；</li>
     *   <li>加 max 上限保护（正常做题达不到）。</li>
     * </ul>
     *
     * @param total 总分（原始、不封顶）
     * @param base  对数基数（越大越晚进入压缩区，越大低分区斜率越缓）
     * @param k     增益系数（整体缩放）
     * @param max   上限保护（超过则截断，正常做题达不到）
     * @return 展示值（double，调用方四舍五入）
     */
    public static double displayLog(double total, double base, double k, double max) {
        if (total <= 0) {
            return 0.0;
        }
        double b = (base <= 0 || !Double.isFinite(base)) ? 50.0 : base;
        double kk = (k <= 0 || !Double.isFinite(k)) ? 100.0 : k;
        double v = kk * Math.log(1.0 + total / b);
        if (v < 0) {
            v = 0;
        }
        if (max > 0 && v > max) {
            v = max;
        }
        return v;
    }
}
