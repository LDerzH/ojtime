package com.ojtime.web.spam;

import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 刷屏检测（纯行为判断，不涉及内容含义）。
 *
 * <p><b>判定口径</b>：只认「同一个用户 → 同一个接收对象 → 时间窗口内 → 条数超阈值 → 重复内容占比超阈值」
 * 四条同时成立。这样能避开所有正常的重复行为：</p>
 * <ul>
 *   <li>同一句话分别发给不同的人（接收对象不同）→ 不算</li>
 *   <li>隔几分钟才发一次（窗口外）→ 不算</li>
 *   <li>转发/复制别人的通知（接收对象通常不同）→ 不算</li>
 *   <li>连发几条短回复「同意」「+1」但没超阈值 → 不算</li>
 * </ul>
 *
 * <p><b>不判断内容含义</b>：本服务完全不看文本语义，只看「是否重复」「多快多密」，
 * 因此不会出现文字狱式误判。脏话等语义判定仍由敏感词库负责。</p>
 *
 * <p><b>fail-open</b>：任何异常都不阻断正常发送。</p>
 */
@Service
public class SpamGuard {

    private static final Logger log = LoggerFactory.getLogger(SpamGuard.class);

    // ---------------- 配置键 ------------------
    public static final String ENABLED = "spam.enabled";
    public static final String WINDOW_SECONDS = "spam.windowSeconds";
    public static final String MAX_COUNT = "spam.maxCount";
    public static final String DUPLICATE_RATIO = "spam.duplicateRatio";
    public static final String SAME_TARGET_ONLY = "spam.sameTargetOnly";
    public static final String LIMIT_ENABLED = "spam.limitEnabled";
    public static final String MUTE_THRESHOLD = "spam.muteThreshold";
    public static final String MUTE_DURATION = "spam.muteDuration";
    public static final String EXEMPT_STAFF = "spam.exemptStaff";

    /** 默认值 */
    private static final int DEF_WINDOW_SECONDS = 60;
    private static final int DEF_MAX_COUNT = 5;
    private static final int DEF_DUPLICATE_RATIO = 50;
    private static final int DEF_MUTE_THRESHOLD = 3;
    private static final int DEF_MUTE_DURATION = 600;

    private final SystemSettingMapper settingMapper;

    /** 发送记录：key = uid|scope|targetId → 时间戳队列 */
    private final Map<String, Deque<Entry>> histories = new ConcurrentHashMap<>();
    /** 违规计数：uid|scope|targetId → 次数（用于累计禁言） */
    private final Map<String, Deque<Long>> violations = new ConcurrentHashMap<>();

    public SpamGuard(SystemSettingMapper settingMapper) {
        this.settingMapper = settingMapper;
    }

    /** 一条发送记录。 */
    private record Entry(long ts, String norm) {
    }

    /**
     * 检测是否刷屏。命中不改变任何状态以外的行为由调用方决定。
     *
     * @param uid      发送者
     * @param scope    场景（pm / discussion_reply / solution_reply）
     * @param targetId 接收对象（私信=对方 uid；帖子回复=帖子 id）
     * @param text     发送内容（仅用于算重复率，不做语义判断）
     * @return 命中信息；未命中返回 null
     */
    public Verdict check(long uid, String scope, String targetId, String text) {
        try {
            if (!bool(ENABLED, true)) {
                return null;
            }
            int windowSeconds = intVal(WINDOW_SECONDS, DEF_WINDOW_SECONDS);
            int maxCount = intVal(MAX_COUNT, DEF_MAX_COUNT);
            int dupRatio = intVal(DUPLICATE_RATIO, DEF_DUPLICATE_RATIO);
            boolean sameTargetOnly = bool(SAME_TARGET_ONLY, true);

            long now = System.currentTimeMillis();
            long from = now - windowSeconds * 1000L;
            // sameTargetOnly=false 时把不同接收对象合并统计
            String key = uid + "|" + scope + "|" + (sameTargetOnly ? targetId : "*");

            Deque<Entry> q = histories.computeIfAbsent(key, k -> new ArrayDeque<>());
            String norm = normalize(text);

            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst().ts() < from) {
                    q.pollFirst();
                }
                int total = q.size() + 1;
                if (total >= maxCount) {
                    // 统计窗口内（含本条）与最新内容相同的比例
                    int dup = 1;
                    for (Entry e : q) {
                        if (e.norm().equals(norm)) {
                            dup++;
                        }
                    }
                    int ratio = dup * 100 / total;
                    if (ratio >= dupRatio) {
                        // 先记录这条，便于后续窗口判断
                        q.addLast(new Entry(now, norm));
                        return new Verdict(total, ratio, windowSeconds, dup);
                    }
                }
                q.addLast(new Entry(now, norm));
            }
            return null;
        } catch (Exception e) {
            log.warn("刷屏检测异常（fail-open）: {}", e.toString());
            return null;
        }
    }

    /**
     * 记录一次违规并判断是否该禁言。
     *
     * @return 需要禁言的秒数；0 表示不禁言
     */
    public int recordViolationAndMaybeMute(long uid, String scope, String targetId) {
        try {
            if (!bool(LIMIT_ENABLED, true)) {
                return 0;
            }
            int threshold = intVal(MUTE_THRESHOLD, DEF_MUTE_THRESHOLD);
            int duration = intVal(MUTE_DURATION, DEF_MUTE_DURATION);

            String key = uid + "|" + scope;
            long now = System.currentTimeMillis();
            // 违规计数的观察窗口用 1 小时，避免历史旧账累加
            long from = now - 3600_000L;

            Deque<Long> q = violations.computeIfAbsent(key, k -> new ArrayDeque<>());
            synchronized (q) {
                while (!q.isEmpty() && q.peekFirst() < from) {
                    q.pollFirst();
                }
                q.addLast(now);
                if (q.size() >= threshold) {
                    q.clear();
                    return duration;
                }
            }
            return 0;
        } catch (Exception e) {
            log.warn("刷屏违规计数异常（fail-open）: {}", e.toString());
            return 0;
        }
    }

    /** 是否豁免教师/管理员。 */
    public boolean exemptStaff() {
        return bool(EXEMPT_STAFF, true);
    }

    // ---------------- 内部 ----------------

    /** 归一化：去掉所有空白，用于判断「是否重复」。 */
    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replaceAll("\\s+", "").trim();
    }

    private String raw(String key) {
        SystemSetting s = settingMapper.selectById(key);
        return s == null ? null : s.getValue();
    }

    private boolean bool(String key, boolean def) {
        String v = raw(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        String t = v.trim().toLowerCase();
        if ("true".equals(t) || "1".equals(t) || "on".equals(t) || "yes".equals(t)) {
            return true;
        }
        if ("false".equals(t) || "0".equals(t) || "off".equals(t) || "no".equals(t)) {
            return false;
        }
        return def;
    }

    private int intVal(String key, int def) {
        String v = raw(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            int n = Integer.parseInt(v.trim());
            return n > 0 ? n : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** 命中结果。 */
    public record Verdict(int count, int duplicateRatio, int windowSeconds, int duplicates) {
    }
}
