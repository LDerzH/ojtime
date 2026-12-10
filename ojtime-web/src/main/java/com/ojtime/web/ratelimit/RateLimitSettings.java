package com.ojtime.web.ratelimit;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.setting.SystemSetting;
import com.ojtime.web.setting.mapper.SystemSettingMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 限流策略配置（阶段 142「限流联动」）。
 *
 * <p>配置存于 {@code system_setting}（键见常量）。读取走 {@link #load()}（带默认值兜底，
 * 供热路径调用）；写入走 {@link #update(Map)}（权限 {@code system.sensitive}，写审计）。</p>
 *
 * <p>两类配置：</p>
 * <ul>
 *   <li><b>敏感词命中联动限流</b>：命中后对该用户施加一段冷却时长（{@code rate.onSensitive.*}）</li>
 *   <li><b>纯频率限流</b>：窗口内最多 N 次（{@code rate.&lt;scope&gt;.*}，四类作用域各自可配）</li>
 * </ul>
 */
@Service
public class RateLimitSettings {

    public static final String KEY_ENABLED = "rate.enabled";
    public static final String KEY_EXEMPT_STAFF = "rate.exemptStaff";

    // ---- 敏感词命中联动限流 ----
    public static final String KEY_ON_SENSITIVE_ENABLED = "rate.onSensitive.enabled";
    public static final String KEY_ON_SENSITIVE_DURATION = "rate.onSensitive.durationMinutes";
    public static final String KEY_ON_SENSITIVE_SCOPES = "rate.onSensitive.scopes";

    /**
     * 作用域配置键：{@code rate.<scope>.enabled} / {@code rate.<scope>.windowSeconds} / {@code rate.<scope>.max}。
     */
    public static String keyEnabled(String scope) {
        return "rate." + scope + ".enabled";
    }

    public static String keyWindow(String scope) {
        return "rate." + scope + ".windowSeconds";
    }

    public static String keyMax(String scope) {
        return "rate." + scope + ".max";
    }

    /** 单个作用域的运行期配置。 */
    public record ScopeCfg(boolean enabled, int windowSeconds, int max) {
    }

    /** 运行期配置快照。 */
    public record Cfg(boolean enabled,
                      boolean exemptStaff,
                      boolean onSensitiveEnabled,
                      int onSensitiveDurationMinutes,
                      Set<String> onSensitiveScopes,
                      Map<String, ScopeCfg> scopes) {

        /** 取某作用域的频率配置；未知作用域 → null。 */
        public ScopeCfg forScope(String scope) {
            return scope == null ? null : scopes.get(scope);
        }
    }

    // ---- 默认值 ----
    private static final boolean DEF_ENABLED = true;
    private static final boolean DEF_EXEMPT_STAFF = true;
    private static final boolean DEF_ON_SENSITIVE_ENABLED = true;
    private static final int DEF_ON_SENSITIVE_DURATION = 10;
    private static final String DEF_ON_SENSITIVE_SCOPES = "post,pm,record,upload";

    private static final int DEF_WINDOW_POST = 60;
    private static final int DEF_MAX_POST = 10;
    private static final int DEF_WINDOW_PM = 60;
    private static final int DEF_MAX_PM = 10;
    private static final int DEF_WINDOW_RECORD = 60;
    private static final int DEF_MAX_RECORD = 20;
    private static final int DEF_WINDOW_UPLOAD = 60;
    private static final int DEF_MAX_UPLOAD = 20;

    private static final int MAX_WINDOW_SECONDS = 86_400;
    private static final int MAX_COUNT = 100_000;
    private static final int MAX_DURATION_MINUTES = 525_600; // 一年

    private final SystemSettingMapper settingMapper;

    public RateLimitSettings(SystemSettingMapper settingMapper) {
        this.settingMapper = settingMapper;
    }

    /** 读取当前生效配置（含默认值兜底）。 */
    public Cfg load() {
        boolean enabled = parseBool(raw(KEY_ENABLED), DEF_ENABLED);
        boolean exemptStaff = parseBool(raw(KEY_EXEMPT_STAFF), DEF_EXEMPT_STAFF);
        boolean onSensitive = parseBool(raw(KEY_ON_SENSITIVE_ENABLED), DEF_ON_SENSITIVE_ENABLED);
        int duration = parseInt(raw(KEY_ON_SENSITIVE_DURATION), DEF_ON_SENSITIVE_DURATION,
                1, MAX_DURATION_MINUTES);
        Set<String> scopes = parseScope(raw(KEY_ON_SENSITIVE_SCOPES), DEF_ON_SENSITIVE_SCOPES);

        Map<String, ScopeCfg> scopeMap = new LinkedHashMap<>();
        scopeMap.put(RateScope.POST, scopeCfg(RateScope.POST, DEF_WINDOW_POST, DEF_MAX_POST));
        scopeMap.put(RateScope.PM, scopeCfg(RateScope.PM, DEF_WINDOW_PM, DEF_MAX_PM));
        scopeMap.put(RateScope.RECORD, scopeCfg(RateScope.RECORD, DEF_WINDOW_RECORD, DEF_MAX_RECORD));
        scopeMap.put(RateScope.UPLOAD, scopeCfg(RateScope.UPLOAD, DEF_WINDOW_UPLOAD, DEF_MAX_UPLOAD));

        return new Cfg(enabled, exemptStaff, onSensitive, duration, scopes, scopeMap);
    }

    private ScopeCfg scopeCfg(String scope, int defWindow, int defMax) {
        boolean en = parseBool(raw(keyEnabled(scope)), true);
        int window = parseInt(raw(keyWindow(scope)), defWindow, 1, MAX_WINDOW_SECONDS);
        int max = parseInt(raw(keyMax(scope)), defMax, 1, MAX_COUNT);
        return new ScopeCfg(en, window, max);
    }

    /** 管理端读取全部配置（字符串形式，便于表单回显）。 */
    public Map<String, String> readAll() {
        Cfg c = load();
        Map<String, String> m = new LinkedHashMap<>();
        m.put(KEY_ENABLED, String.valueOf(c.enabled()));
        m.put(KEY_EXEMPT_STAFF, String.valueOf(c.exemptStaff()));
        m.put(KEY_ON_SENSITIVE_ENABLED, String.valueOf(c.onSensitiveEnabled()));
        m.put(KEY_ON_SENSITIVE_DURATION, String.valueOf(c.onSensitiveDurationMinutes()));
        m.put(KEY_ON_SENSITIVE_SCOPES, String.join(",", c.onSensitiveScopes()));
        for (String scope : RateScope.ALL) {
            ScopeCfg sc = c.forScope(scope);
            if (sc == null) {
                continue;
            }
            m.put(keyEnabled(scope), String.valueOf(sc.enabled()));
            m.put(keyWindow(scope), String.valueOf(sc.windowSeconds()));
            m.put(keyMax(scope), String.valueOf(sc.max()));
        }
        return m;
    }

    /** 管理端写入（权限 system.sensitive）；仅接受本模块键，非法值 400。 */
    @Audit(action = "rate.settings.update", targetType = "setting")
    @Transactional
    public Map<String, String> update(Map<String, String> updates) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限修改限流策略");
        if (updates == null || updates.isEmpty()) {
            throw new IllegalArgumentException("没有要保存的配置项");
        }
        Map<String, String> norm = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String k = e.getKey();
            String v = e.getValue() == null ? "" : e.getValue().trim();
            switch (k) {
                case KEY_ENABLED, KEY_EXEMPT_STAFF, KEY_ON_SENSITIVE_ENABLED -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case KEY_ON_SENSITIVE_DURATION ->
                        norm.put(k, String.valueOf(requireInt(k, v, 1, MAX_DURATION_MINUTES)));
                case KEY_ON_SENSITIVE_SCOPES -> {
                    Set<String> scopes = RateScope.normalize(splitCsv(v));
                    if (scopes.isEmpty()) {
                        throw new IllegalArgumentException("命中联动限流作用域不能为空");
                    }
                    norm.put(k, String.join(",", scopes));
                }
                default -> {
                    // rate.<scope>.{enabled,windowSeconds,max}
                    String[] parts = k.split("\\.");
                    if (parts.length != 3 || !"rate".equals(parts[0])
                            || !RateScope.ALL.contains(parts[1])) {
                        throw new IllegalArgumentException("不允许的配置项: " + k);
                    }
                    String scope = parts[1];
                    switch (parts[2]) {
                        case "enabled" -> {
                            if (!isBool(v)) {
                                throw new IllegalArgumentException(k + " 必须为 true / false");
                            }
                            norm.put(k, v.toLowerCase());
                        }
                        case "windowSeconds" ->
                                norm.put(k, String.valueOf(requireInt(k, v, 1, MAX_WINDOW_SECONDS)));
                        case "max" ->
                                norm.put(k, String.valueOf(requireInt(k, v, 1, MAX_COUNT)));
                        default -> throw new IllegalArgumentException("不允许的配置项: " + k);
                    }
                }
            }
        }
        Map<String, String> before = new LinkedHashMap<>();
        for (String k : norm.keySet()) {
            before.put(k, rawWithDefault(k));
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

    private String raw(String key) {
        SystemSetting row = settingMapper.selectById(key);
        return row == null ? null : row.getValue();
    }

    private String rawWithDefault(String key) {
        String v = raw(key);
        return v == null ? "" : v;
    }

    private static boolean parseBool(String v, boolean def) {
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

    private static int parseInt(String v, int def, int min, int max) {
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            int x = Integer.parseInt(v.trim());
            if (x < min || x > max) {
                return def;
            }
            return x;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static Set<String> parseScope(String v, String def) {
        if (v == null || v.isBlank()) {
            return RateScope.normalize(splitCsv(def));
        }
        Set<String> s = RateScope.normalize(splitCsv(v));
        return s.isEmpty() ? RateScope.normalize(splitCsv(def)) : s;
    }

    private static Set<String> splitCsv(String v) {
        Set<String> out = new LinkedHashSet<>();
        if (v == null) {
            return out;
        }
        for (String s : v.split("[,，;；]")) {
            if (!s.isBlank()) {
                out.add(s.trim());
            }
        }
        return out;
    }

    private static boolean isBool(String v) {
        if (v == null) {
            return false;
        }
        String t = v.trim().toLowerCase();
        return "true".equals(t) || "false".equals(t) || "1".equals(t) || "0".equals(t)
                || "on".equals(t) || "off".equals(t) || "yes".equals(t) || "no".equals(t);
    }

    private static int requireInt(String key, String v, int min, int max) {
        if (v == null || v.isBlank()) {
            throw new IllegalArgumentException(key + " 不能为空");
        }
        int x;
        try {
            x = Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(key + " 必须为整数");
        }
        if (x < min || x > max) {
            throw new IllegalArgumentException(key + " 必须在 [" + min + ", " + max + "] 之间");
        }
        return x;
    }
}
