package com.ojtime.web.problem.dto;

import lombok.Data;

/**
 * 自测运行结果（阶段59）。
 */
@Data
public class RunCodeResultVO {

    /** 运行状态：OK / CE / RE / TLE / MLE / SE */
    private String status;

    /** 程序标准输出（超出 64KB 上限时截断） */
    private String stdout;

    /** 程序标准错误（同样受输出上限约束） */
    private String stderr;

    /** 运行耗时（CPU 时间），单位毫秒 */
    private int timeMs;

    /** 运行内存峰值，单位 KB */
    private int memoryKb;

    /** 编译错误信息（status=CE 时非空；其余为 null） */
    private String compileMessage;

    /** stdout/stderr 是否因超过输出上限（64KB）被截断 */
    private boolean truncated;
}
