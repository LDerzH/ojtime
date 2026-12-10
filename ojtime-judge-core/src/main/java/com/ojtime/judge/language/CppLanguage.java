package com.ojtime.judge.language;

import com.ojtime.judge.model.CompileOptions;

import java.util.ArrayList;
import java.util.List;

/**
 * C++ 语言（g++）。
 *
 * <p>源文件 {@code src.cpp}，编译产物 {@code src}（box 内相对路径）。</p>
 *
 * <p><b>编译口径</b>（可调）：</p>
 * <ul>
 *   <li>{@code -std=} —— 由 {@link CompileOptions#getCppStd()} 指定（如 {@code c++17}）；
 *       {@code null}/空 = 不加该参数，沿用 g++ 默认（gnu++17）。</li>
 *   <li>{@code -O2} —— 由 {@link CompileOptions#isOptimize()} 决定；未显式指定时默认开启
 *       （兼容历史行为）。</li>
 * </ul>
 *
 * <p>命令形如 {@code g++ src.cpp -o src -O2 -std=c++17}（各参数位置对 g++ 无影响）。
 * 不传 {@link CompileOptions}（{@link #compileCommand(String, String)}）时输出与旧版一致：
 * {@code g++ src.cpp -o src -O2}。</p>
 */
public final class CppLanguage implements Language {

    /** g++ 可执行文件绝对路径（box 内） */
    private static final String GXX = "/usr/bin/g++";

    @Override
    public String sourceFileName() {
        return "src.cpp";
    }

    @Override
    public boolean needsCompile() {
        return true;
    }

    /** 无编译选项：等同于「默认标准 + 开启 -O2」，保持历史命令不变。 */
    @Override
    public List<String> compileCommand(String sourceFileName, String productName) {
        return compileCommand(sourceFileName, productName, null);
    }

    @Override
    public List<String> compileCommand(String sourceFileName, String productName, CompileOptions options) {
        List<String> cmd = new ArrayList<>(8);
        cmd.add(GXX);
        cmd.add(sourceFileName);
        cmd.add("-o");
        cmd.add(productName);
        if (options == null || options.isOptimize()) {
            cmd.add("-O2");
        }
        if (options != null) {
            String std = options.normalizedStd();
            if (std != null) {
                cmd.add("-std=" + std);
            }
        }
        // 静态链接 libstdc++：本机 g++ 较新（libstdc++ 6.0.34 / CXXABI_1.3.15），
        // 而判题运行环境（isolate box）的 libstdc++ 较旧，动态链接会报 CXXABI_1.3.15 not found。
        // 静态链接后运行不依赖系统 libstdc++，彻底规避 ABI 不匹配。
        cmd.add("-static-libstdc++");
        return cmd;
    }

    @Override
    public List<String> runCommand(String productName) {
        return List.of("./" + productName);
    }

    @Override
    public String compileProductName() {
        return "src";
    }
}
