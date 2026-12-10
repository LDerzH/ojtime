package com.ojtime.judge.language;

import com.ojtime.judge.model.CompileOptions;

import java.util.List;

/**
 * 判题语言抽象（阶段 6）：把「源文件名 / 是否编译 / 编译命令 / 运行命令 / 产物名」
 * 从沙箱内核中抽离，使 {@code IsolateSandbox} 无需关心具体语言差异。
 *
 * <p>实现类是无状态、不可变的；工厂 {@link Languages#of(String)} 负责按语言标识解析。</p>
 *
 * <p>命令均为<b>box 内</b>要执行的命令（即 isolate {@code --} 之后的参数），
 * 工具路径一律使用绝对路径（如 {@code /usr/bin/g++}），避免依赖 box 内 PATH。</p>
 */
public interface Language {

    /** box 内源文件名（如 src.cpp / src.py / Main.java）。 */
    String sourceFileName();

    /** 是否需要编译：编译型（C++/Java）为 true，解释型（Python）为 false。 */
    boolean needsCompile();

    /**
     * box 内编译命令参数字符串列表（不含 isolate 包装），仅在 {@link #needsCompile()} 为 true 时调用。
     *
     * @param sourceFileName 源文件名（同 {@link #sourceFileName()}）
     * @param productName    产物名（同 {@link #compileProductName()}）
     * @return 编译命令参数，如 {@code [/usr/bin/g++, src.cpp, -o, src, -O2]}
     */
    List<String> compileCommand(String sourceFileName, String productName);

    /**
     * 带编译选项的编译命令（默认委托 {@link #compileCommand(String, String)}）。
     *
     * <p>只有 C++ 覆盖此方法以支持 {@code -std} 与 {@code -O2} 开关；
     * Python / Java 等语言沿用默认实现，行为不变。</p>
     *
     * @param sourceFileName 源文件名（同 {@link #sourceFileName()}）
     * @param productName    产物名（同 {@link #compileProductName()}）
     * @param options        编译选项，可为 {@code null}（等价于语言默认）
     * @return 编译命令参数
     */
    default List<String> compileCommand(String sourceFileName, String productName, CompileOptions options) {
        return compileCommand(sourceFileName, productName);
    }

    /**
     * box 内运行命令参数字符串列表（不含 isolate 包装）。
     *
     * @param productName 产物名（同 {@link #compileProductName()}）
     * @return 运行命令参数，如 {@code [./src]} / {@code [/usr/bin/python3, src.py]} / {@code [/usr/bin/java, Main]}
     */
    List<String> runCommand(String productName);

    /**
     * 感知内存限制的运行命令（默认委托 {@link #runCommand(String)}）。
     *
     * <p>Java 覆盖此方法注入 {@code -Xmx}，把堆上限设成「题面内存限制 + 非堆开销余量」，
     * 使堆能一路提交到 RSS 越过 {@code --cg-mem}，由 cgroup OOM 精确报 MLE；
     * 否则 JVM 会在提交堆失败时自行抛 OutOfMemoryError 退化为 RE。</p>
     *
     * @param productName    产物名（同 {@link #compileProductName()}）
     * @param memoryLimitKb  题面内存限制（KB，对应 isolate {@code --cg-mem}）
     * @return 运行命令参数
     */
    default List<String> runCommand(String productName, int memoryLimitKb) {
        return runCommand(productName);
    }

    /** 编译产物名（编译型语言拷贝到运行箱时用；解释型语言返回源文件名本身）。 */
    String compileProductName();

    /**
     * 编译产物的文件后缀（用于把编译箱中所有该后缀产物拷入运行箱）。
     * 默认空串表示仅拷贝 {@link #compileProductName()} 单文件；
     * Java 返回 {@code .class}，因 javac 可能产出多个 .class（内部类 / 多顶层类）。
     */
    default String compileProductSuffix() {
        return "";
    }

    /**
     * 编译步虚拟地址空间上限（isolate {@code --mem}，KB）。
     * C++/Python 沿用 524288；Java 因 JVM 需保留多 GB 虚拟地址（压缩类空间 1GB + 元空间 + 堆）而更大。
     */
    default int compileMemoryKb() {
        return 524288;
    }

    /**
     * 运行步虚拟地址空间上限（isolate {@code --mem}，KB）。
     * C++/Python 取 524288 与题限的较大者；Java 因 JVM 虚拟地址需求而更大。
     * 注意：这是 RLIMIT_AS（虚拟地址）上限，真正物理限制由 {@code --cg-mem}（题目内存限制）约束。
     */
    default int runMemoryKb(int memoryLimitKb) {
        return Math.max(524288, memoryLimitKb);
    }

    /** 运行步进程/线程数上限（isolate {@code --processes}）。Java 因 JVM 多线程而更大。 */
    default int runProcesses() {
        return 10;
    }

    /**
     * 沙箱内需额外只读挂入的主机目录（isolate {@code --dir} 参数）。
     * 默认空；Java 因工具链符号链接需要 /etc/alternatives 与 JDK 配置目录。
     */
    default List<String> extraDirArgs() {
        return List.of();
    }
}
