package com.ojtime.web.auth;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 账号字段校验（<b>唯一出处</b>）。
 *
 * <p>用户名 / 邮箱的格式规则集中定义在此，供以下三处<b>共用同一套逻辑</b>，
 * 避免各写一遍导致口径漂移：</p>
 * <ul>
 *   <li>公开注册 —— {@link AuthService#register}；</li>
 *   <li>批量导入 —— {@code com.ojtime.web.admin.UserImportService}；</li>
 *   <li>管理员单个添加 —— {@code com.ojtime.web.admin.AdminUserService#create}。</li>
 * </ul>
 *
 * <p>邮箱统一 <b>trim + 小写</b> 后落库，唯一性按「大小写不敏感」比较。</p>
 */
public final class AccountValidator {

    /** 用户名格式：3~32 位字母 / 数字 / 下划线，且不能是纯数字。 */
    public static final Pattern USERNAME_RE = Pattern.compile("^(?=.*[A-Za-z_])[A-Za-z0-9_]{3,32}$");

    /**
     * 邮箱格式：形如 {@code a@b.c} —— 非空本地部分 + @ + 非空域名 + 点 + 非空后缀。
     * 简单可靠即可，不引入新依赖。
     */
    public static final Pattern EMAIL_RE = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    public static final int USERNAME_MIN = 3;
    public static final int USERNAME_MAX = 32;
    public static final int CULTURE_CLASS_MAX = 32;

    /**
     * 禁止使用的用户名（145，<b>大小写不敏感</b>）：系统保留名 / 易混淆名。
     *
     * <p><b>仅「修改用户名」功能使用</b>（{@link AuthService#renameSelf} 与
     * {@code AdminUserService#rename}）；注册 / 批量导入 / 管理员添加<b>不</b>套用此名单，
     * 以免误伤历史已占用这些名字的账号。</p>
     */
    private static final Set<String> RESERVED_USERNAMES = Set.of(
            "guest", "admin", "root", "administrator", "ojtime", "teacher", "student", "owner");

    private AccountValidator() {
    }

    /** 是否为禁止使用的用户名（trim 后大小写不敏感比对）。 */
    public static boolean isReservedUsername(String raw) {
        return RESERVED_USERNAMES.contains(trim(raw).toLowerCase(Locale.ROOT));
    }

    /** trim；null → 空串。 */
    public static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    /** 用户名格式是否合法（trim 后按 {@link #USERNAME_RE} 判定）。 */
    public static boolean isValidUsername(String raw) {
        return USERNAME_RE.matcher(trim(raw)).matches();
    }

    /** 邮箱格式是否合法（trim 后按 {@link #EMAIL_RE} 判定；空串视为不合法）。 */
    public static boolean isValidEmail(String raw) {
        String e = trim(raw);
        return !e.isEmpty() && EMAIL_RE.matcher(e).matches();
    }

    /**
     * 校验并规范化用户名（trim）。
     *
     * @return 规范化后的用户名
     * @throws IllegalArgumentException 长度或字符集不合法（映射 HTTP 400）
     */
    public static String validateUsername(String raw) {
        String username = trim(raw);
        if (username.length() < USERNAME_MIN || username.length() > USERNAME_MAX) {
            throw new IllegalArgumentException("用户名长度需在 3-32 位之间");
        }
        if (!USERNAME_RE.matcher(username).matches()) {
            throw new IllegalArgumentException("用户名只能包含字母、数字、下划线，且不能为纯数字");
        }
        return username;
    }

    /**
     * 规范化邮箱（trim + 小写）；空串 → {@code null}。<b>不校验格式</b>。
     */
    public static String normalizeEmail(String raw) {
        String e = trim(raw);
        return e.isEmpty() ? null : e.toLowerCase(Locale.ROOT);
    }

    /**
     * 校验并规范化「必填」邮箱（trim + 小写）。
     *
     * @return 小写后的邮箱
     * @throws IllegalArgumentException 缺失或格式不合法（映射 HTTP 400）
     */
    public static String validateEmail(String raw) {
        String e = trim(raw);
        if (e.isEmpty()) {
            throw new IllegalArgumentException("请输入邮箱");
        }
        if (!EMAIL_RE.matcher(e).matches()) {
            throw new IllegalArgumentException("邮箱格式不正确");
        }
        return e.toLowerCase(Locale.ROOT);
    }

    /**
     * 规范化并校验文化课班级（行政班，自由文本，≤32 字，禁止控制字符；空白 → {@code null}）。
     */
    public static String normalizeCultureClass(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.length() > CULTURE_CLASS_MAX || trimmed.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("文化课班级最多 " + CULTURE_CLASS_MAX + " 字，且不能包含控制字符");
        }
        return trimmed.isEmpty() ? null : trimmed;
    }
}
