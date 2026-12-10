package com.ojtime.web.ratelimit;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 限流作用域常量（阶段 142「限流联动」）。
 *
 * <p>与敏感词体系解耦：本模块只关心「频率」，不关心内容。四类默认作用域与发布点一一对应：</p>
 * <ul>
 *   <li>{@link #POST}   发帖 / 回复（讨论区）</li>
 *   <li>{@link #PM}     发送私信</li>
 *   <li>{@link #RECORD} 提交评测</li>
 *   <li>{@link #UPLOAD} 上传图片 / 文件</li>
 * </ul>
 *
 * <p>与 {@code MuteScope} 的区别：禁言把「发布题解」单列（solution），限流按滥用面归并为
 * 发帖/私信/评测/上传四类；题解发布归入 POST（同属「发帖/回复」语义）。</p>
 */
public final class RateScope {

    private RateScope() {
    }

    /** 发帖 / 回复（讨论区）。 */
    public static final String POST = "post";
    /** 发送私信。 */
    public static final String PM = "pm";
    /** 提交评测。 */
    public static final String RECORD = "record";
    /** 上传图片 / 文件。 */
    public static final String UPLOAD = "upload";

    /** 全部合法作用域。 */
    public static final Set<String> ALL = Set.of(POST, PM, RECORD, UPLOAD);

    /**
     * 归一化并校验作用域集合：跳过空项、trim、转小写、去重；出现未知作用域抛 400。
     *
     * @param in 原始集合（可为 null）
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
                throw new IllegalArgumentException("未知限流作用域: " + s);
            }
            out.add(v);
        }
        return out;
    }

    /** 作用域的中文名。 */
    public static String labelZh(String scope) {
        if (scope == null) {
            return "";
        }
        return switch (scope) {
            case POST -> "发帖 / 回复";
            case PM -> "发送私信";
            case RECORD -> "提交评测";
            case UPLOAD -> "上传图片";
            default -> scope;
        };
    }
}
