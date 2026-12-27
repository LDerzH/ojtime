package com.ojtime.web.contest;

import com.ojtime.web.contest.dto.ContestPageVO;
import com.ojtime.web.contest.entity.Contest;

import java.time.OffsetDateTime;
import java.util.Locale;

/**
 * 比赛/作业服务的纯静态辅助（无状态、无依赖）。
 *
 * <p>从 {@link ContestService} 抽出，仅做字符串/状态归一化，行为完全等价。</p>
 */
public final class ContestSupport {

    private ContestSupport() {
    }

    /** 依据时间窗计算展示状态：upcoming / running / ended。 */
    public static String computeStatus(Contest c) {
        OffsetDateTime now = OffsetDateTime.now();
        if (c.getBeginAt() != null && now.isBefore(c.getBeginAt())) {
            return "upcoming";
        }
        if (c.getEndAt() != null && now.isAfter(c.getEndAt())) {
            return "ended";
        }
        return "running";
    }

    static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** 横幅图片 URL 归一化：空串 / 空白 → null（回到默认样式）；超长截断保护。 */
    static String normalizeBannerUrl(String url) {
        if (url == null) {
            return null;
        }
        String u = url.trim();
        if (u.isEmpty()) {
            return null;
        }
        return u.length() > 512 ? u.substring(0, 512) : u;
    }

    static String normalizeKind(String kind) {
        if (kind == null || kind.isBlank()) {
            return "contest";
        }
        String k = kind.trim().toLowerCase(Locale.ROOT);
        if (!"contest".equals(k) && !"homework".equals(k)) {
            throw new IllegalArgumentException("kind 仅支持 contest / homework");
        }
        return k;
    }

    static String normalizeRule(String rule) {
        if (rule == null || rule.isBlank()) {
            return "ACM";
        }
        String r = rule.trim().toUpperCase(Locale.ROOT);
        if (!"ACM".equals(r) && !"OI".equals(r) && !"IOI".equals(r) && !"LEDO".equals(r)) {
            throw new IllegalArgumentException("rule 仅支持 ACM / OI / IOI / LEDO（乐多）");
        }
        return r;
    }

    static ContestPageVO emptyPage(long page, long size) {
        ContestPageVO vo = new ContestPageVO();
        vo.setTotal(0);
        vo.setPage(page);
        vo.setSize(size);
        return vo;
    }

    /**
     * 依据封榜配置解析出<b>绝对封榜时刻</b>（统一存 {@code contest.lock_at}）。
     *
     * <ul>
     *   <li>{@code freezeEnabled=false}：关闭封榜，返回 {@code null}（清空）。</li>
     *   <li>{@code lockMinutesBeforeEnd != null}：相对封榜，返回 {@code endAt - N 分钟}；
     *       未提供结束时间则 400。</li>
     *   <li>否则：采用绝对时间 {@code lockAt}（可为 null）。</li>
     * </ul>
     *
     * @return 绝对封榜时刻；null 表示不封榜
     */
    static OffsetDateTime resolveLockAt(Boolean freezeEnabled, OffsetDateTime lockAt,
                                        Integer lockMinutesBeforeEnd, OffsetDateTime endAt) {
        if (Boolean.FALSE.equals(freezeEnabled)) {
            return null;
        }
        if (lockMinutesBeforeEnd != null) {
            if (lockMinutesBeforeEnd < 0) {
                throw new IllegalArgumentException("封榜提前分钟数不能为负");
            }
            if (endAt == null) {
                throw new IllegalArgumentException("使用「结束前 N 分钟」封榜时必须设置结束时间");
            }
            return endAt.minusMinutes(lockMinutesBeforeEnd);
        }
        return lockAt;
    }
}
