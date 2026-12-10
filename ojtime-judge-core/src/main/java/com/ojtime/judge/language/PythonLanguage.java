package com.ojtime.judge.language;

import java.util.List;

/**
 * Python 语言（python3，解释执行，无需编译）。
 *
 * <p>源文件 {@code src.py}，直接以 {@code python3 src.py} 运行，无独立编译产物。</p>
 */
public final class PythonLanguage implements Language {

    /** python3 可执行文件绝对路径（box 内） */
    private static final String PYTHON3 = "/usr/bin/python3";

    @Override
    public String sourceFileName() {
        return "src.py";
    }

    @Override
    public boolean needsCompile() {
        return false;
    }

    @Override
    public List<String> compileCommand(String sourceFileName, String productName) {
        // 解释型语言不编译，此方法不应被调用
        return List.of();
    }

    @Override
    public List<String> runCommand(String productName) {
        return List.of(PYTHON3, productName);
    }

    @Override
    public String compileProductName() {
        // 无独立产物：源文件即“产物”，运行命令引用它
        return sourceFileName();
    }
}
