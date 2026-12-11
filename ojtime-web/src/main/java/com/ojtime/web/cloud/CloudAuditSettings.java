package com.ojtime.web.cloud;

import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 云端审核配置 + 每日额度控制（阿里云内容安全）。
 *
 * <p><b>分层审核定位</b>：云端是第二层，只对指定场景调用。本地规则先拦，
 * 云端只兜底，避免全量调用产生费用。</p>
 *
 * <p><b>费用护栏</b>：每日调用上限（默认 500 次），当天用满即停止调用，
 * 绝不失控。计数器按日期滚动，重启归零（宁可多放过，不可超支）。</p>
 */
@Service
public class CloudAuditSettings {

    private static final Logger log = LoggerFactory.getLogger(CloudAuditSettings.class);

    // ---------------- 配置键 ----------------
    public static final String ENABLED = "cloud.audit.enabled";
    public static final String AK_ID = "cloud.audit.akId";
    public static final String AK_SECRET = "cloud.audit.akSecret";
    public static final String SERVICE = "cloud.audit.service";
    public static final String SCOPES = "cloud.audit.scopes";
    public static final String DAILY_LIMIT = "cloud.audit.dailyLimit";
    public static final String TIMEOUT_MS = "cloud.audit.timeoutMs";
    /** 私信按「收件人」年级送审：配置年级 id，逗号分隔；空=不按收件人年级送审（阶段212）。 */
    public static final String PM_TO_GRADES = "audit.pm.toGrades";
    /** 私信按「发件人」年级送审：配置年级 id，逗号分隔；空=不按发件人年级送审（阶段212）。 */
    public static final String PM_FROM_GRADES = "audit.pm.fromGrades";

    private final SystemSettingMapper settingMapper;

    /** 当日调用计数：日期 → 次数 */
    private final Map<LocalDate, AtomicInteger> counters = new ConcurrentHashMap<>();

    public CloudAuditSettings(SystemSettingMapper settingMapper) {
        this.settingMapper = settingMapper;
    }

    /** 阿里云配置（备用方案）。 */
    public record AliyunCfg(String accessKeyId, String accessKeySecret, String service, int timeoutMs) {
        public boolean usable() {
            return accessKeyId != null && !accessKeyId.isBlank()
                    && accessKeySecret != null && !accessKeySecret.isBlank();
        }

        public boolean enabled() {
            return usable();
        }
    }

    /** 主方案配置：OpenAI 兼容接口。 */
    public record PrimaryCfg(String baseUrl, String apiKey, String model, int timeoutMs, boolean enabled) {
        public boolean usable() {
            return baseUrl != null && !baseUrl.isBlank()
                    && apiKey != null && !apiKey.isBlank()
                    && model != null && !model.isBlank();
        }
    }

    /** 主方案（OpenAI 兼容）。 */
    public PrimaryCfg primary() {
        return new PrimaryCfg(
                defStr("audit.primary.baseUrl", ""),
                raw("audit.primary.apiKey"),
                defStr("audit.primary.model", ""),
                defInt("audit.primary.timeoutMs", 5000),
                defBool("audit.primary.enabled", true)
        );
    }

    /** 备用方案（阿里云内容安全）。 */
    public AliyunCfg backup() {
        return aliyun();
    }

    public AliyunCfg aliyun() {
        return new AliyunCfg(
                raw(AK_ID),
                raw(AK_SECRET),
                defStr(SERVICE, "comment_detection"),
                defInt(TIMEOUT_MS, 3000)
        );
    }

    public boolean enabled() {
        return defBool(ENABLED, false);
    }

    String siteBaseUrl() {
        return raw("site.baseUrl");
    }

    /** 解析逗号分隔的年级 id 集合（忽略空项与非法值）。 */
    public java.util.Set<Long> gradeIds(String key) {
        String raw = raw(key);
        java.util.Set<Long> out = new java.util.LinkedHashSet<>();
        if (raw == null || raw.isBlank()) {
            return out;
        }
        for (String part : raw.split(",")) {
            String t = part.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                long v = Long.parseLong(t);
                if (v > 0) {
                    out.add(v);
                }
            } catch (NumberFormatException ignore) {
                // 非法项忽略
            }
        }
        return out;
    }

    /** 收件人年级是否需要送审。 */
    public boolean pmReviewByToGrade(Long gradeId) {
        return gradeId != null && gradeIds(PM_TO_GRADES).contains(gradeId);
    }

    /** 发件人年级是否需要送审。 */
    public boolean pmReviewByFromGrade(Long gradeId) {
        return gradeId != null && gradeIds(PM_FROM_GRADES).contains(gradeId);
    }

    /** 该场景是否送云端（如 discussion / solution / pm）。私信默认不送。 */
    public boolean scopeEnabled(String scope) {
        String raw = raw(SCOPES);
        if (raw == null || raw.isBlank()) {
            return "discussion".equals(scope);
        }
        Set<String> set = new LinkedHashSet<>(Arrays.asList(raw.split(",")));
        return set.stream().anyMatch(s -> s.trim().equalsIgnoreCase(scope));
    }

    /**
     * 消耗一次额度。返回 true 表示本次允许调用。
     * 达到每日上限后返回 false，调用方直接放行（不送云端）。
     */
    public boolean tryConsume() {
        // 0 = 不限次数（站长口径：填 0 表示不做额度限制）
        int limit = rawInt(DAILY_LIMIT, 500);
        if (limit <= 0) {
            return true;
        }
        LocalDate today = LocalDate.now();
        AtomicInteger c = counters.computeIfAbsent(today, k -> new AtomicInteger(0));
        // 清理往日计数，避免内存增长
        counters.keySet().removeIf(d -> !d.equals(today));
        while (true) {
            int cur = c.get();
            if (cur >= limit) {
                return false;
            }
            if (c.compareAndSet(cur, cur + 1)) {
                return true;
            }
        }
    }

    /** 今日已用次数（管理后台展示）。 */
    public int usedToday() {
        AtomicInteger c = counters.get(LocalDate.now());
        return c == null ? 0 : c.get();
    }

    /** 读取原始值（调试用）。 */
    public String rawPublic(String key) {
        return raw(key);
    }

    // ---------------- 内部 ----------------
    private String raw(String key) {
        SystemSetting s = settingMapper.selectById(key);
        return s == null ? null : s.getValue();
    }

    private boolean defBool(String key, boolean def) {
        String v = raw(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        String t = v.trim().toLowerCase();
        if ("true".equals(t) || "1".equals(t) || "on".equals(t)) {
            return true;
        }
        if ("false".equals(t) || "0".equals(t) || "off".equals(t)) {
            return false;
        }
        return def;
    }

    /** 读取整数（允许 0 与负数，用于「0=不限」这类语义）。 */
    private int rawInt(String key, int def) {
        String v = raw(key);
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private int defInt(String key, int def) {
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

    private String defStr(String key, String def) {
        String v = raw(key);
        return (v == null || v.isBlank()) ? def : v.trim();
    }
}
