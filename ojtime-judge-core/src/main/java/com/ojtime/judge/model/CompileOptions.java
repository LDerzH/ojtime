package com.ojtime.judge.model;

/**
 * 编译 / 运行选项（编译型语言与解释型语言通用）。
 *
 * <p>承载两类信息：</p>
 * <ul>
 *   <li>{@link #getCppStd()} —— C++ 标准（如 {@code c++17}）；{@code null}/空串 = 不传 {@code -std}
 *       （沿用 g++ 默认，即 gnu++17）。</li>
 *   <li>{@link #getCppOptimize()} —— 是否开启 {@code -O2}；{@code null} 视为默认开启，
 *       以保持历史行为（旧版 {@code CppLanguage} 恒开 {@code -O2}）。</li>
 * </ul>
 *
 * <p>本类为纯数据载体，不做合法性校验——标准白名单在 web 层处理。</p>
 */
public class CompileOptions {

    /** C++ 标准，如 {@code c++17}；null/空 = 不指定（沿用编译器默认）。 */
    private String cppStd;

    /** 是否开启 -O2；null = 默认开启（兼容旧行为）。 */
    private Boolean cppOptimize;

    public CompileOptions() {
    }

    public CompileOptions(String cppStd, Boolean cppOptimize) {
        this.cppStd = cppStd;
        this.cppOptimize = cppOptimize;
    }

    public String getCppStd() {
        return cppStd;
    }

    public void setCppStd(String cppStd) {
        this.cppStd = cppStd;
    }

    public Boolean getCppOptimize() {
        return cppOptimize;
    }

    public void setCppOptimize(Boolean cppOptimize) {
        this.cppOptimize = cppOptimize;
    }

    /** 是否追加 {@code -O2}：未显式指定时默认 {@code true}。 */
    public boolean isOptimize() {
        return cppOptimize == null || cppOptimize;
    }

    /** 归一后的标准串（去首尾空白；空串归一为 {@code null}）。 */
    public String normalizedStd() {
        if (cppStd == null) {
            return null;
        }
        String s = cppStd.trim();
        return s.isEmpty() ? null : s;
    }
}
