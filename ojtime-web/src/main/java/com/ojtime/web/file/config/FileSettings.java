package com.ojtime.web.file.config;

import com.ojtime.web.setting.SystemSettingService;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 文件 / 图床配置读取（135）：{@code file.*} 全部配置项。
 *
 * <p>白名单 + 默认值登记在 {@code SettingDefaults}（管理端可调，见方案 §4.5）；
 * 本类只做「读 + 类型解析 + 兜底」，缺省/非法值一律回退代码内默认，绝不抛错阻断上传。</p>
 *
 * <p>读原始值走 {@link SystemSettingService#getRaw(String)}（含默认值兜底、不经掩码）。</p>
 */
@Service
public class FileSettings {

    /** 默认允许的扩展名。 */
    public static final String DEFAULT_ALLOWED_EXT = "png,jpg,jpeg,gif,webp";
    /** 默认单文件上限（MB）。 */
    public static final int DEFAULT_MAX_SIZE_MB = 5;
    /** 默认每用户每分钟上传次数。 */
    public static final int DEFAULT_RATE_PER_MINUTE = 20;
    /** 默认每用户配额（MB）。 */
    public static final int DEFAULT_QUOTA_PER_USER_MB = 200;
    /** 默认磁盘最低剩余（MB）。 */
    public static final int DEFAULT_MIN_FREE_MB = 1024;
    /** 默认最大像素数。 */
    public static final long DEFAULT_MAX_PIXELS = 40_000_000L;

    private final SystemSettingService settingService;

    public FileSettings(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    /** 上传总开关（默认开；关 = 所有上传 400，已有图片仍可读）。 */
    public boolean uploadEnabled() {
        return parseBool(raw("file.uploadEnabled"), true);
    }

    /** 单文件上限（MB，默认 5；非法值回退默认）。 */
    public int maxSizeMb() {
        return clampInt(raw("file.maxSizeMb"), DEFAULT_MAX_SIZE_MB, 1, 1024);
    }

    /** 单文件上限（字节）。 */
    public long maxSizeBytes() {
        return (long) maxSizeMb() * 1024L * 1024L;
    }

    /** 允许的扩展名集合（小写；jpeg 归一为 jpg）。 */
    public Set<String> allowedExt() {
        Set<String> out = new LinkedHashSet<>();
        String v = raw("file.allowedExt");
        if (v == null || v.isBlank()) {
            v = DEFAULT_ALLOWED_EXT;
        }
        for (String s : v.split(",")) {
            String t = s.trim().toLowerCase(Locale.ROOT);
            if (t.isEmpty()) {
                continue;
            }
            if ("jpeg".equals(t)) {
                t = "jpg";
            }
            out.add(t);
        }
        if (out.isEmpty()) {
            for (String s : DEFAULT_ALLOWED_EXT.split(",")) {
                out.add(s);
            }
        }
        return out;
    }

    /** 每用户每分钟上传次数（0 = 不限）。 */
    public int ratePerMinute() {
        return clampInt(raw("file.ratePerMinute"), DEFAULT_RATE_PER_MINUTE, 0, 100000);
    }

    /** 每用户总配额（MB，0 = 不限）。 */
    public int quotaPerUserMb() {
        return clampInt(raw("file.quotaPerUserMb"), DEFAULT_QUOTA_PER_USER_MB, 0, 10_000_000);
    }

    /** 每用户总配额（字节，0 = 不限）。 */
    public long quotaBytes() {
        return (long) quotaPerUserMb() * 1024L * 1024L;
    }

    /** {@code /api/files/{id}} 是否公开读（默认 true）。 */
    public boolean publicRead() {
        return parseBool(raw("file.publicRead"), true);
    }

    /** 磁盘最低剩余（MB，0 = 不检查）。 */
    public int minFreeMb() {
        return clampInt(raw("file.minFreeMb"), DEFAULT_MIN_FREE_MB, 0, 10_000_000);
    }

    /** 最大像素数（宽×高，防解码炸弹）。 */
    public long maxPixels() {
        return clampLong(raw("file.maxPixels"), DEFAULT_MAX_PIXELS, 1, 4_000_000_000L);
    }

    // ------------------------------------------------------------------
    // 内部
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
        Long n = parseLongOrNull(v);
        if (n == null) {
            return def;
        }
        long c = Math.max(min, Math.min(max, n));
        return (int) c;
    }

    private static long clampLong(String v, long def, long min, long max) {
        Long n = parseLongOrNull(v);
        if (n == null) {
            return def;
        }
        return Math.max(min, Math.min(max, n));
    }

    private static Long parseLongOrNull(String v) {
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
