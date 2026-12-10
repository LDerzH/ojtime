package com.ojtime.web.sensitive;

import com.ojtime.web.audit.Audit;
import com.ojtime.web.audit.AuditContext;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.message.mute.MuteScope;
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
 * 敏感词策略配置（阶段「敏感词过滤 + 自动禁言」）。
 *
 * <p>配置存于 {@code system_setting}（键见常量）。读取走 {@link #load()}（带默认值兜底，
 * 供热路径调用）；写入走 {@link #update(Map)}（权限 {@code system.sensitive}，写审计）。</p>
 */
@Service
public class SensitiveSettings {

    public static final String KEY_ENABLED = "sensitive.enabled";
    public static final String KEY_ACTION = "sensitive.action";
    public static final String KEY_MUTE_DURATION = "sensitive.muteDuration";
    public static final String KEY_MUTE_THRESHOLD = "sensitive.muteThreshold";
    public static final String KEY_MUTE_SCOPE = "sensitive.muteScope";
    public static final String KEY_NORMALIZE = "sensitive.normalize";
    public static final String KEY_MUTE_WINDOW_MINUTES = "sensitive.muteWindowMinutes";
    public static final String KEY_AUTO_MUTE = "sensitive.autoMute";
    public static final String KEY_EXEMPT_STAFF = "sensitive.exemptStaff";
    // ---- 变体识别开关（下一轮「变体识别」）----
    public static final String KEY_VARIANT_PINYIN = "sensitive.variant.pinyin";
    public static final String KEY_VARIANT_SYMBOL = "sensitive.variant.symbol";
    public static final String KEY_VARIANT_EMOJI = "sensitive.variant.emoji";
    public static final String KEY_VARIANT_COLLAPSE = "sensitive.variant.collapse";
    // ---- 图片审核（OCR / 多模态）配置（阶段「敏感词 · 图片审核」）----
    public static final String KEY_OCR_ENABLED = "sensitive.ocr.enabled";
    public static final String KEY_OCR_PROVIDER = "sensitive.ocr.provider";
    public static final String KEY_OCR_BASE_URL = "sensitive.ocr.baseUrl";
    public static final String KEY_OCR_MODEL = "sensitive.ocr.model";
    public static final String KEY_OCR_API_KEY = "sensitive.ocr.apiKey";
    public static final String KEY_OCR_TIMEOUT = "sensitive.ocr.timeoutMs";
    public static final String KEY_OCR_PROMPT = "sensitive.ocr.prompt";

    public static final String ACTION_BLOCK = "block";
    public static final String ACTION_REPLACE = "replace";

    private final SystemSettingMapper settingMapper;

    public SensitiveSettings(SystemSettingMapper settingMapper) {
        this.settingMapper = settingMapper;
    }

    /** 运行期配置快照。 */
    public record Cfg(boolean enabled,
                      String action,
                      int muteDurationSeconds,
                      int muteThreshold,
                      Set<String> muteScope,
                      boolean normalize,
                      int muteWindowMinutes,
                      boolean autoMute,
                      boolean exemptStaff,
                      boolean variantPinyin,
                      boolean variantSymbol,
                      boolean variantEmoji,
                      boolean variantCollapse) {

        /** 归一化流水线选项（供 {@link SensitiveNormalizer}）。 */
        public SensitiveNormalizer.Options normalizeOptions() {
            return new SensitiveNormalizer.Options(normalize, variantSymbol, variantEmoji, variantCollapse);
        }
    }

    // ---- 默认值 ----
    private static final boolean DEF_ENABLED = true;
    private static final String DEF_ACTION = ACTION_BLOCK;
    private static final int DEF_MUTE_DURATION = 1800;   // 30 分钟
    private static final int DEF_MUTE_THRESHOLD = 3;
    private static final String DEF_MUTE_SCOPE = "post,solution,pm";
    private static final boolean DEF_NORMALIZE = true;
    private static final int DEF_MUTE_WINDOW_MINUTES = 1440;
    private static final boolean DEF_AUTO_MUTE = true;
    private static final boolean DEF_EXEMPT_STAFF = true;
    private static final boolean DEF_VARIANT_PINYIN = true;
    private static final boolean DEF_VARIANT_SYMBOL = true;
    private static final boolean DEF_VARIANT_EMOJI = true;
    private static final boolean DEF_VARIANT_COLLAPSE = true;

    /** 读取当前生效配置（含默认值兜底）。 */
    public Cfg load() {
        boolean enabled = parseBool(raw(KEY_ENABLED), DEF_ENABLED);
        String action = normalizeAction(raw(KEY_ACTION));
        int dur = parseInt(raw(KEY_MUTE_DURATION), DEF_MUTE_DURATION, 0, 30 * 24 * 3600);
        int thr = parseInt(raw(KEY_MUTE_THRESHOLD), DEF_MUTE_THRESHOLD, 1, 100000);
        Set<String> scope = parseScope(raw(KEY_MUTE_SCOPE));
        boolean normalize = parseBool(raw(KEY_NORMALIZE), DEF_NORMALIZE);
        int window = parseInt(raw(KEY_MUTE_WINDOW_MINUTES), DEF_MUTE_WINDOW_MINUTES, 1, 525600);
        boolean autoMute = parseBool(raw(KEY_AUTO_MUTE), DEF_AUTO_MUTE);
        boolean exemptStaff = parseBool(raw(KEY_EXEMPT_STAFF), DEF_EXEMPT_STAFF);
        boolean vPinyin = parseBool(raw(KEY_VARIANT_PINYIN), DEF_VARIANT_PINYIN);
        boolean vSymbol = parseBool(raw(KEY_VARIANT_SYMBOL), DEF_VARIANT_SYMBOL);
        boolean vEmoji = parseBool(raw(KEY_VARIANT_EMOJI), DEF_VARIANT_EMOJI);
        boolean vCollapse = parseBool(raw(KEY_VARIANT_COLLAPSE), DEF_VARIANT_COLLAPSE);
        return new Cfg(enabled, action, dur, thr, scope, normalize, window, autoMute, exemptStaff,
                vPinyin, vSymbol, vEmoji, vCollapse);
    }

    /** 管理端读取全部配置（字符串形式，便于表单回显）。 */
    public Map<String, String> readAll() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(KEY_ENABLED, String.valueOf(load().enabled()));
        m.put(KEY_ACTION, load().action());
        m.put(KEY_MUTE_DURATION, String.valueOf(load().muteDurationSeconds()));
        m.put(KEY_MUTE_THRESHOLD, String.valueOf(load().muteThreshold()));
        m.put(KEY_MUTE_SCOPE, String.join(",", load().muteScope()));
        m.put(KEY_NORMALIZE, String.valueOf(load().normalize()));
        m.put(KEY_MUTE_WINDOW_MINUTES, String.valueOf(load().muteWindowMinutes()));
        m.put(KEY_AUTO_MUTE, String.valueOf(load().autoMute()));
        m.put(KEY_EXEMPT_STAFF, String.valueOf(load().exemptStaff()));
        m.put(KEY_VARIANT_PINYIN, String.valueOf(load().variantPinyin()));
        m.put(KEY_VARIANT_SYMBOL, String.valueOf(load().variantSymbol()));
        m.put(KEY_VARIANT_EMOJI, String.valueOf(load().variantEmoji()));
        m.put(KEY_VARIANT_COLLAPSE, String.valueOf(load().variantCollapse()));
        // 刷屏限流（阶段208）
        m.put("spam.enabled", defRaw("spam.enabled", "true"));
        m.put("spam.windowSeconds", defRaw("spam.windowSeconds", "60"));
        m.put("spam.maxCount", defRaw("spam.maxCount", "5"));
        m.put("spam.duplicateRatio", defRaw("spam.duplicateRatio", "50"));
        m.put("spam.sameTargetOnly", defRaw("spam.sameTargetOnly", "true"));
        m.put("spam.limitEnabled", defRaw("spam.limitEnabled", "true"));
        m.put("spam.muteThreshold", defRaw("spam.muteThreshold", "3"));
        m.put("spam.muteDuration", defRaw("spam.muteDuration", "600"));
        m.put("spam.exemptStaff", defRaw("spam.exemptStaff", "true"));
        // 云端审核（阶段209，阿里云）：akSecret 打码，留空不改
        m.put("cloud.audit.enabled", defRaw("cloud.audit.enabled", "false"));
        m.put("cloud.audit.akId", defRaw("cloud.audit.akId", ""));
        m.put("cloud.audit.akSecret", maskSecret(raw("cloud.audit.akSecret")));
        m.put("cloud.audit.service", defRaw("cloud.audit.service", "comment_detection"));
        m.put("cloud.audit.scopes", defRaw("cloud.audit.scopes", "discussion"));
        m.put("cloud.audit.dailyLimit", defRaw("cloud.audit.dailyLimit", "500"));
        m.put("cloud.audit.timeoutMs", defRaw("cloud.audit.timeoutMs", "3000"));
        // 内容审核 AI 主方案（阶段210）
        m.put("audit.enabled", defRaw("audit.enabled", "false"));
        m.put("audit.scopes", defRaw("audit.scopes", defRaw("cloud.audit.scopes", "discussion")));
        m.put("audit.dailyLimit", defRaw("audit.dailyLimit", defRaw("cloud.audit.dailyLimit", "500")));
        m.put("audit.primary.enabled", defRaw("audit.primary.enabled", "true"));
        m.put("audit.primary.baseUrl", defRaw("audit.primary.baseUrl", ""));
        m.put("audit.primary.apiKey", maskSecret(raw("audit.primary.apiKey")));
        m.put("audit.primary.model", defRaw("audit.primary.model", ""));
        m.put("audit.primary.timeoutMs", defRaw("audit.primary.timeoutMs", "5000"));
        m.put("audit.backup.enabled", defRaw("audit.backup.enabled", "true"));
        return m;
    }

    /** 读取原始值，缺失时给默认。 */
    private String defRaw(String key, String def) {
        String v = raw(key);
        return (v == null || v.isBlank()) ? def : v;
    }

    /** 密钥打码：非空时显示固定占位，便于前端判断「已配置」。 */
    private static String maskSecret(String v) {
        return (v == null || v.isBlank()) ? "" : "********";
    }

    /** 管理端写入（权限 system.sensitive）；仅接受本模块键，非法值 400。 */
    @Audit(action = "sensitive.settings.update", targetType = "setting")
    @Transactional
    public Map<String, String> update(Map<String, String> updates) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限修改敏感词策略");
        if (updates == null || updates.isEmpty()) {
            throw new IllegalArgumentException("没有要保存的配置项");
        }
        // 校验
        Map<String, String> norm = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String k = e.getKey();
            String v = e.getValue() == null ? "" : e.getValue().trim();
            switch (k) {
                case KEY_ENABLED, KEY_NORMALIZE, KEY_AUTO_MUTE, KEY_EXEMPT_STAFF,
                     KEY_VARIANT_PINYIN, KEY_VARIANT_SYMBOL, KEY_VARIANT_EMOJI, KEY_VARIANT_COLLAPSE -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case KEY_ACTION -> {
                    String a = v.toLowerCase();
                    if (!ACTION_BLOCK.equals(a) && !ACTION_REPLACE.equals(a)) {
                        throw new IllegalArgumentException("sensitive.action 必须为 block 或 replace");
                    }
                    norm.put(k, a);
                }
                case KEY_MUTE_DURATION -> norm.put(k, String.valueOf(requireInt(k, v, 0, 30 * 24 * 3600)));
                case KEY_MUTE_THRESHOLD -> norm.put(k, String.valueOf(requireInt(k, v, 1, 100000)));
                case KEY_MUTE_WINDOW_MINUTES -> norm.put(k, String.valueOf(requireInt(k, v, 1, 525600)));
                // ---- 刷屏限流（阶段208）----
                case "spam.enabled", "spam.sameTargetOnly", "spam.limitEnabled", "spam.exemptStaff" -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case "spam.windowSeconds" -> norm.put(k, String.valueOf(requireInt(k, v, 5, 3600)));
                case "spam.maxCount" -> norm.put(k, String.valueOf(requireInt(k, v, 2, 1000)));
                case "spam.duplicateRatio" -> norm.put(k, String.valueOf(requireInt(k, v, 10, 100)));
                case "spam.muteThreshold" -> norm.put(k, String.valueOf(requireInt(k, v, 1, 1000)));
                case "spam.muteDuration" -> norm.put(k, String.valueOf(requireInt(k, v, 0, 30 * 24 * 3600)));
                // ---- 云端审核（阶段209，阿里云内容安全）----
                case "cloud.audit.enabled" -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case "cloud.audit.dailyLimit", "audit.dailyLimit" -> norm.put(k, String.valueOf(requireInt(k, v, 0, 1000000)));
                // ---- 内容审核 AI：主方案（OpenAI 兼容，阶段210）----
                case "audit.enabled", "audit.primary.enabled", "audit.backup.enabled" -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case "audit.primary.timeoutMs" -> norm.put(k, String.valueOf(requireInt(k, v, 500, 30000)));
                case "audit.primary.baseUrl", "audit.primary.model", "audit.scopes" -> norm.put(k, v);
                case "cloud.audit.timeoutMs" -> norm.put(k, String.valueOf(requireInt(k, v, 500, 30000)));
                case "cloud.audit.akId", "cloud.audit.service", "cloud.audit.scopes" ->
                        norm.put(k, v);
                case "cloud.audit.akSecret" -> {
                    // 打码值 / 空值 = 不修改已有密钥
                    if (!v.isBlank() && !"********".equals(v)) {
                        norm.put(k, v);
                    }
                }
                case "audit.primary.apiKey" -> {
                    // 打码值 / 空值 = 不修改已有密钥
                    if (!v.isBlank() && !"********".equals(v)) {
                        norm.put(k, v);
                    }
                }
                case KEY_MUTE_SCOPE -> {
                    Set<String> scopes = MuteScope.normalize(splitCsv(v));
                    if (scopes.isEmpty()) {
                        throw new IllegalArgumentException("禁用范围不能为空");
                    }
                    norm.put(k, String.join(",", scopes));
                }
                default -> throw new IllegalArgumentException("不允许的配置项: " + k);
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

    // ==================================================================
    // 图片审核（OCR / 多模态）配置
    // ==================================================================

    /** 图片审核运行期配置快照（含明文 apiKey，仅供客户端使用，切勿落日志/响应）。 */
    public record OcrCfg(boolean enabled, String provider, String baseUrl, String model,
                         String apiKey, int timeoutMs, String prompt) {

        public boolean usable() {
            return enabled
                    && baseUrl != null && !baseUrl.isBlank()
                    && model != null && !model.isBlank()
                    && apiKey != null && !apiKey.isBlank();
        }
    }

    private static final boolean DEF_OCR_ENABLED = true;
    private static final String DEF_OCR_PROVIDER = "ark";
    private static final String DEF_OCR_BASE_URL = "https://ark.cn-beijing.volces.com/api/v3";
    private static final String DEF_OCR_MODEL = "doubao-seed-2-0-lite-260428";
    private static final int DEF_OCR_TIMEOUT_MS = 5000;
    private static final String DEF_OCR_PROMPT = "识别图中所有文字，原样输出";
    /** API Key 环境变量兜底（DB 未配置时使用；密钥不写死在代码 / git 里）。 */
    private static final String ENV_OCR_API_KEY = "OJTIME_OCR_API_KEY";

    /** 读取图片审核配置（apiKey 明文；优先 DB，其次环境变量）。 */
    public OcrCfg loadOcr() {
        return new OcrCfg(
                parseBool(raw(KEY_OCR_ENABLED), DEF_OCR_ENABLED),
                defStr(raw(KEY_OCR_PROVIDER), DEF_OCR_PROVIDER),
                defStr(raw(KEY_OCR_BASE_URL), DEF_OCR_BASE_URL),
                defStr(raw(KEY_OCR_MODEL), DEF_OCR_MODEL),
                ocrApiKey(),
                parseInt(raw(KEY_OCR_TIMEOUT), DEF_OCR_TIMEOUT_MS, 500, 60_000),
                defStr(raw(KEY_OCR_PROMPT), DEF_OCR_PROMPT));
    }

    private String ocrApiKey() {
        String v = raw(KEY_OCR_API_KEY);
        if (v != null && !v.isBlank()) {
            return v.trim();
        }
        String env = System.getenv(ENV_OCR_API_KEY);
        return env == null ? "" : env.trim();
    }

    /** 管理端读取（字符串；apiKey 打码，绝不回显明文）。 */
    public Map<String, String> readOcr() {
        OcrCfg c = loadOcr();
        Map<String, String> m = new LinkedHashMap<>();
        m.put(KEY_OCR_ENABLED, String.valueOf(c.enabled()));
        m.put(KEY_OCR_PROVIDER, c.provider());
        m.put(KEY_OCR_BASE_URL, c.baseUrl());
        m.put(KEY_OCR_MODEL, c.model());
        m.put(KEY_OCR_API_KEY, maskKey(c.apiKey()));
        m.put(KEY_OCR_TIMEOUT, String.valueOf(c.timeoutMs()));
        m.put(KEY_OCR_PROMPT, c.prompt());
        return m;
    }

    /**
     * 管理端写入图片审核配置（权限 system.sensitive）。
     *
     * <p>apiKey 特殊处理：<b>留空 / 与当前打码值相同 → 不修改</b>；否则写入新明文。
     * 审计 before 值对 apiKey 打码，不留明文。</p>
     */
    @Audit(action = "sensitive.ocr.settings.update", targetType = "setting")
    @Transactional
    public Map<String, String> updateOcr(Map<String, String> updates) {
        PermissionService.require(PermKeys.SENSITIVE_MANAGE, "无权限修改图片审核配置");
        if (updates == null || updates.isEmpty()) {
            throw new IllegalArgumentException("没有要保存的配置项");
        }
        OcrCfg cur = loadOcr();
        Map<String, String> norm = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : updates.entrySet()) {
            String k = e.getKey();
            String v = e.getValue() == null ? "" : e.getValue().trim();
            switch (k) {
                case KEY_OCR_ENABLED -> {
                    if (!isBool(v)) {
                        throw new IllegalArgumentException(k + " 必须为 true / false");
                    }
                    norm.put(k, v.toLowerCase());
                }
                case KEY_OCR_PROVIDER -> {
                    if (v.isBlank() || v.length() > 64) {
                        throw new IllegalArgumentException("provider 不能为空且不超过 64 字符");
                    }
                    norm.put(k, v);
                }
                case KEY_OCR_BASE_URL -> {
                    if (!v.startsWith("http://") && !v.startsWith("https://")) {
                        throw new IllegalArgumentException("baseUrl 必须以 http:// 或 https:// 开头");
                    }
                    if (v.length() > 255) {
                        throw new IllegalArgumentException("baseUrl 不超过 255 字符");
                    }
                    norm.put(k, v);
                }
                case KEY_OCR_MODEL -> {
                    if (v.isBlank() || v.length() > 128) {
                        throw new IllegalArgumentException("model 不能为空且不超过 128 字符");
                    }
                    norm.put(k, v);
                }
                case KEY_OCR_API_KEY -> {
                    // 留空 / 打码值 → 不修改（保持原密钥）
                    boolean unchanged = v.isBlank() || isMasked(v)
                            || v.equals(maskKey(cur.apiKey()));
                    if (!unchanged) {
                        if (v.length() > 512) {
                            throw new IllegalArgumentException("apiKey 过长");
                        }
                        norm.put(k, v);
                    }
                }
                case KEY_OCR_TIMEOUT -> norm.put(k, String.valueOf(requireInt(k, v, 500, 60_000)));
                case KEY_OCR_PROMPT -> {
                    if (v.isBlank() || v.length() > 1000) {
                        throw new IllegalArgumentException("识别提示词不能为空且不超过 1000 字符");
                    }
                    norm.put(k, v);
                }
                default -> throw new IllegalArgumentException("不允许的配置项: " + k);
            }
        }
        if (norm.isEmpty()) {
            return readOcr();
        }
        Map<String, String> before = new LinkedHashMap<>();
        for (String k : norm.keySet()) {
            before.put(k, KEY_OCR_API_KEY.equals(k) ? maskKey(cur.apiKey()) : rawWithDefault(k));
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
        return readOcr();
    }

    /** 打码：空 → ""；长度 ≤ 4 → "****"；否则 "****" + 后 4 位。 */
    public static String maskKey(String key) {
        if (key == null || key.isBlank()) {
            return "";
        }
        String k = key.trim();
        if (k.length() <= 4) {
            return "****";
        }
        return "****" + k.substring(k.length() - 4);
    }

    private static boolean isMasked(String v) {
        return v != null && v.matches("\\*+");
    }

    private static String defStr(String v, String def) {
        return (v == null || v.isBlank()) ? def : v.trim();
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

    private static String normalizeAction(String v) {
        if (v == null || v.isBlank()) {
            return DEF_ACTION;
        }
        String a = v.trim().toLowerCase();
        return ACTION_REPLACE.equals(a) ? ACTION_REPLACE : ACTION_BLOCK;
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

    private static Set<String> parseScope(String v) {
        if (v == null || v.isBlank()) {
            return MuteScope.normalize(splitCsv(DEF_MUTE_SCOPE));
        }
        Set<String> s = MuteScope.normalize(splitCsv(v));
        return s.isEmpty() ? MuteScope.normalize(splitCsv(DEF_MUTE_SCOPE)) : s;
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
