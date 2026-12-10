package com.ojtime.web.myfile.config;

import com.ojtime.web.myfile.service.UserFileValidator;
import com.ojtime.web.setting.SystemSettingService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 「我的文件」配置读取（136）：{@code myfile.*} 全部配置项。
 *
 * <p>白名单 + 默认值登记在 {@code SettingDefaults}（管理端可调）；本类只做「读 + 解析 + 兜底」，
 * 缺省 / 非法值一律回退代码内默认，绝不抛错阻断上传。</p>
 */
@Service
public class MyFileSettings {

    /** 默认单文件上限（MB）。 */
    public static final int DEFAULT_MAX_SIZE_MB = 20;
    /** 默认每用户配额（MB）。 */
    public static final int DEFAULT_QUOTA_PER_USER_MB = 500;
    /** 默认每分钟上传次数。 */
    public static final int DEFAULT_RATE_PER_MINUTE = 20;
    /** 默认磁盘最低剩余（MB）。 */
    public static final int DEFAULT_MIN_FREE_MB = 1024;

    private final SystemSettingService settingService;

    public MyFileSettings(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    /** 总开关（默认开）。 */
    public boolean enabled() {
        return parseBool(raw("myfile.enabled"), true);
    }

    /** 单文件上限（MB）。 */
    public int maxSizeMb() {
        return clampInt(raw("myfile.maxSizeMb"), DEFAULT_MAX_SIZE_MB, 1, 1024);
    }

    /** 单文件上限（字节）。 */
    public long maxSizeBytes() {
        return (long) maxSizeMb() * 1024L * 1024L;
    }

    /** 允许的扩展名集合（小写）。 */
    public Set<String> allowedExt() {
        Set<String> out = new LinkedHashSet<>();
        String v = raw("myfile.allowedExt");
        if (v == null || v.isBlank()) {
            v = UserFileValidator.DEFAULT_ALLOWED_EXT;
        }
        for (String s : v.split(",")) {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        if (out.isEmpty()) {
            for (String s : UserFileValidator.DEFAULT_ALLOWED_EXT.split(",")) {
                out.add(s);
            }
        }
        return out;
    }

    /** 每用户每分钟上传次数（0 = 不限）。 */
    public int ratePerMinute() {
        return clampInt(raw("myfile.ratePerMinute"), DEFAULT_RATE_PER_MINUTE, 0, 100000);
    }

    /** 每用户总配额（MB，0 = 不限）。 */
    public int quotaPerUserMb() {
        return clampInt(raw("myfile.quotaPerUserMb"), DEFAULT_QUOTA_PER_USER_MB, 0, 10_000_000);
    }

    /** 每用户总配额（字节，0 = 不限）。 */
    public long quotaBytes() {
        return (long) quotaPerUserMb() * 1024L * 1024L;
    }

    /** 磁盘最低剩余（MB，0 = 不检查）。 */
    public int minFreeMb() {
        return clampInt(raw("myfile.minFreeMb"), DEFAULT_MIN_FREE_MB, 0, 10_000_000);
    }

    // ------------------------------------------------------------------

    private String raw(String key) {
        return settingService.getRaw(key);
    }

    private static boolean parseBool(String v, boolean def) {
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

    private static int clampInt(String v, int def, int min, int max) {
        if (v == null || v.isBlank()) {
            return def;
        }
        try {
            long n = Long.parseLong(v.trim());
            return (int) Math.max(min, Math.min(max, n));
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
