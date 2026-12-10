package com.ojtime.judge.language;

import java.util.List;
import java.util.Locale;

/**
 * 语言工厂（阶段 6）：按语言标识解析 {@link Language} 实现。
 *
 * <p>别名（大小写不敏感）：</p>
 * <ul>
 *   <li>{@code cpp} / {@code c++} → {@link CppLanguage}</li>
 *   <li>{@code py} / {@code python} / {@code python3} → {@link PythonLanguage}</li>
 *   <li>{@code java} → {@link JavaLanguage}</li>
 * </ul>
 *
 * <p>不识别时抛 {@link IllegalArgumentException}，异常信息内附带完整支持列表。</p>
 */
public final class Languages {

    /** 人类可读的支持列表（用于异常信息与日志） */
    private static final String SUPPORTED = "cpp/c++, py/python/python3, java";

    private Languages() {
    }

    /**
     * 解析语言标识。
     *
     * @param lang 语言标识（可为 null）
     * @return 对应语言实现
     * @throws IllegalArgumentException 语言为空或不识别
     */
    public static Language of(String lang) {
        if (lang == null || lang.isBlank()) {
            throw new IllegalArgumentException("语言不能为空，支持列表: " + SUPPORTED);
        }
        String l = lang.trim().toLowerCase(Locale.ROOT);
        return switch (l) {
            case "cpp", "c++" -> new CppLanguage();
            case "py", "python", "python3" -> new PythonLanguage();
            case "java" -> new JavaLanguage();
            default -> throw new IllegalArgumentException(
                    "不支持的语言: " + lang + "，支持列表: " + SUPPORTED);
        };
    }

    /** 支持的语言别名（供文档/日志引用）。 */
    public static List<String> supported() {
        return List.of("cpp", "c++", "py", "python", "python3", "java");
    }
}
