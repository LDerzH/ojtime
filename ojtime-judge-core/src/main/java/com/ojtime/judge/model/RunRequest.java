package com.ojtime.judge.model;

/**
 * 一次「自测运行」请求（阶段59）。
 *
 * <p>与 {@link JudgeRequest} 的区别：自测<b>不比对标准答案</b>，只把 {@link #input}
 * 作为 stdin 喂给程序、把 stdout/stderr 原样取回。因此没有 dataDir / checker 概念，
 * 只有单次运行所需的语言、源码、输入与资源限制。</p>
 *
 * <p>字段形状与正式提交保持一致（同样的语言标识、同样的 C++ 编译选项
 * {@code cppStd}/{@code cppOptimize}），以便自测与正式评测口径一致。</p>
 */
public class RunRequest {

    /** 语言标识：cpp / python / java（别名见 {@code Languages} 工厂） */
    private String language;

    /** 源码（源文件完整文本） */
    private String sourceCode;

    /** 标准输入内容；{@code null}/空 = 无输入（送空 stdin） */
    private String input;

    /** 时限，单位毫秒 */
    private int timeLimitMs;

    /** 内存限制，单位 KB（映射 isolate --cg-mem） */
    private int memoryLimitKb;

    /** stdout 输出上限，单位字节；超出截断并标记。&lt;=0 用沙箱默认（64KB） */
    private int outputLimitBytes;

    /**
     * C++ 编译标准（如 {@code c++17}）；{@code null}/空 = 不传 {@code -std}，沿用 g++ 默认。
     * 仅对 language=cpp 生效，其他语言忽略。
     */
    private String cppStd;

    /** C++ 是否开启 {@code -O2}；{@code null} = 默认开启（与正式提交一致）。仅对 cpp 生效。 */
    private Boolean cppOptimize;

    public RunRequest() {
    }

    public RunRequest(String language, String sourceCode, String input,
                      int timeLimitMs, int memoryLimitKb, int outputLimitBytes) {
        this.language = language;
        this.sourceCode = sourceCode;
        this.input = input;
        this.timeLimitMs = timeLimitMs;
        this.memoryLimitKb = memoryLimitKb;
        this.outputLimitBytes = outputLimitBytes;
    }

    /** 组装编译选项（供语言层组装编译/运行命令）。 */
    public CompileOptions compileOptions() {
        return new CompileOptions(cppStd, cppOptimize);
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getSourceCode() {
        return sourceCode;
    }

    public void setSourceCode(String sourceCode) {
        this.sourceCode = sourceCode;
    }

    public String getInput() {
        return input;
    }

    public void setInput(String input) {
        this.input = input;
    }

    public int getTimeLimitMs() {
        return timeLimitMs;
    }

    public void setTimeLimitMs(int timeLimitMs) {
        this.timeLimitMs = timeLimitMs;
    }

    public int getMemoryLimitKb() {
        return memoryLimitKb;
    }

    public void setMemoryLimitKb(int memoryLimitKb) {
        this.memoryLimitKb = memoryLimitKb;
    }

    public int getOutputLimitBytes() {
        return outputLimitBytes;
    }

    public void setOutputLimitBytes(int outputLimitBytes) {
        this.outputLimitBytes = outputLimitBytes;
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
}
