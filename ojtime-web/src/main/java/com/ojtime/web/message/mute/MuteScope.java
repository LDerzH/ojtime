package com.ojtime.web.message.mute;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 禁言范围常量（阶段99）。
 *
 * <p>与 {@code user_mute.scope} 列（JSON 数组文本，如 {@code ["post","record","pm"]}）一一对应；
 * 与项目既有 {@code role.permissions} 一样用 text 存 JSON。</p>
 *
 * <ul>
 *   <li>{@link #POST} 发帖 / 回复（讨论区）</li>
 *   <li>{@link #SOLUTION} 发布题解</li>
 *   <li>{@link #RECORD} 提交评测</li>
 *   <li>{@link #PM} 发送私信</li>
 * </ul>
 */
public final class MuteScope {

    private MuteScope() {
    }

    /** 发帖 / 回复（讨论区）。 */
    public static final String POST = "post";
    /** 发布题解。 */
    public static final String SOLUTION = "solution";
    /** 提交评测。 */
    public static final String RECORD = "record";
    /** 发送私信。 */
    public static final String PM = "pm";

    /** 全部合法范围。 */
    public static final Set<String> ALL = Set.of(POST, SOLUTION, RECORD, PM);

    /**
     * 归一化并校验范围集合：跳过空项、trim、转小写、去重；出现未知范围抛 400。
     *
     * @param in 原始范围集合（可为 null）
     * @return 保持输入顺序的集合（可能为空，永不为 null）
     */
    public static Set<String> normalize(Collection<String> in) {
        Set<String> out = new LinkedHashSet<>();
        if (in == null) {
            return out;
        }
        for (String s : in) {
            if (s == null || s.isBlank()) {
                continue;
            }
            String v = s.trim().toLowerCase();
            if (!ALL.contains(v)) {
                throw new IllegalArgumentException("未知禁言范围: " + s);
            }
            out.add(v);
        }
        return out;
    }

    /** 范围的中文名（用于通知文案）。 */
    public static String labelZh(String scope) {
        if (scope == null) {
            return "";
        }
        return switch (scope) {
            case POST -> "发帖 / 回复";
            case SOLUTION -> "发布题解";
            case RECORD -> "提交评测";
            case PM -> "发送私信";
            default -> scope;
        };
    }
}
