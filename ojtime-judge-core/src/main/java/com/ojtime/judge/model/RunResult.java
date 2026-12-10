package com.ojtime.judge.model;

import com.ojtime.judge.enums.RunStatus;

/**
 * 一次「自测运行」的结果（阶段59）。
 */
public class RunResult {

    /** 运行状态：OK / CE / RE / TLE / MLE / SE */
    private RunStatus status;

    /** 程序 stdout（超出输出上限时被截断） */
    private String stdout;

    /** 程序 stderr（同样受输出上限约束） */
    private String stderr;

    /** 运行耗时（CPU 时间），单位毫秒 */
    private int timeMs;

    /** 运行内存峰值，单位 KB */
    private int memoryKb;

    /** 编译错误信息（CE 时非空；其余为 null） */
    private String compileMessage;

    /** stdout/stderr 是否因超过输出上限被截断 */
    private boolean truncated;

    public RunResult() {
    }

    public RunResult(RunStatus status, String stdout, String stderr, int timeMs, int memoryKb,
                     String compileMessage, boolean truncated) {
        this.status = status;
        this.stdout = stdout;
        this.stderr = stderr;
        this.timeMs = timeMs;
        this.memoryKb = memoryKb;
        this.compileMessage = compileMessage;
        this.truncated = truncated;
    }

    public RunStatus getStatus() {
        return status;
    }

    public void setStatus(RunStatus status) {
        this.status = status;
    }

    public String getStdout() {
        return stdout;
    }

    public void setStdout(String stdout) {
        this.stdout = stdout;
    }

    public String getStderr() {
        return stderr;
    }

    public void setStderr(String stderr) {
        this.stderr = stderr;
    }

    public int getTimeMs() {
        return timeMs;
    }

    public void setTimeMs(int timeMs) {
        this.timeMs = timeMs;
    }

    public int getMemoryKb() {
        return memoryKb;
    }

    public void setMemoryKb(int memoryKb) {
        this.memoryKb = memoryKb;
    }

    public String getCompileMessage() {
        return compileMessage;
    }

    public void setCompileMessage(String compileMessage) {
        this.compileMessage = compileMessage;
    }

    public boolean isTruncated() {
        return truncated;
    }

    public void setTruncated(boolean truncated) {
        this.truncated = truncated;
    }
}
