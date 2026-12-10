package com.ojtime.web.realname;

/**
 * 实名认证状态（阶段49）。
 *
 * <p>三态（+拒绝）由「角色」驱动：提交 / 通过 / 拒绝时自动更换用户所挂的对应角色，
 * 角色绑定可在系统设置里动态调整（见 {@link RealnameSettings}）。</p>
 */
public final class RealnameStatus {

    private RealnameStatus() {
    }

    /** 未提交。 */
    public static final int UNSUBMITTED = 0;
    /** 已提交，待审核。 */
    public static final int PENDING = 1;
    /** 已通过。 */
    public static final int APPROVED = 2;
    /** 已拒绝。 */
    public static final int REJECTED = 3;

    /** 状态中文名（未知返回「未知」）。 */
    public static String labelOf(int status) {
        return switch (status) {
            case UNSUBMITTED -> "未提交";
            case PENDING -> "待审核";
            case APPROVED -> "已通过";
            case REJECTED -> "已拒绝";
            default -> "未知";
        };
    }

    /**
     * 某状态对应的「角色绑定设置键」（指向 {@link RealnameSettings} 的三条配置）。
     *
     * <p>未提交 / 已拒绝 → 未实名组；待审核 → 待审组；已通过 → 通过组（默认内置「学生」）。</p>
     *
     * @return 设置键（非 null）
     */
    public static String settingKeyOf(int status) {
        return switch (status) {
            case PENDING -> RealnameSettings.KEY_PENDING;
            case APPROVED -> RealnameSettings.KEY_APPROVED;
            default -> RealnameSettings.KEY_UNVERIFIED;
        };
    }

    /** 状态值是否合法。 */
    public static boolean isValid(int status) {
        return status >= UNSUBMITTED && status <= REJECTED;
    }
}
