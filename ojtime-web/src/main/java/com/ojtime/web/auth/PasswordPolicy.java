package com.ojtime.web.auth;

/**
 * 密码规则（唯一出处）。
 *
 * <p>与公开注册（{@link AuthService#register}）保持一致：明文密码长度至少
 * {@link #MIN_LENGTH} 位，且不做 trim（前后空格也是密码的一部分）。</p>
 *
 * <p>本类只做纯校验，不依赖 Spring 容器，供注册 / 自助改密 / 管理员重置复用。</p>
 */
public final class PasswordPolicy {

    /** 密码最小长度（与注册一致）。 */
    public static final int MIN_LENGTH = 6;

    private PasswordPolicy() {
    }

    /**
     * 校验新密码是否合规并返回原值（不 trim）。
     *
     * @param raw 明文新密码（可为 null）
     * @return 合规的密码原值
     * @throws IllegalArgumentException 不合规（映射 HTTP 400）
     */
    public static String validate(String raw) {
        String pwd = raw == null ? "" : raw;
        if (pwd.length() < MIN_LENGTH) {
            throw new IllegalArgumentException("密码至少 " + MIN_LENGTH + " 位");
        }
        return pwd;
    }
}
