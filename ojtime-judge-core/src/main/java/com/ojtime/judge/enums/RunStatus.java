package com.ojtime.judge.enums;

/**
 * 自测运行（run-once）结果状态。
 *
 * <p>与正式判题的 {@link JudgeStatus} 不同：自测没有「题目标准答案」，因此不存在
 * AC/WA 概念，只描述一次「编译 + 运行」的机器结果。取值：</p>
 * <ul>
 *   <li>{@link #OK} —— 程序正常结束（退出码 0）</li>
 *   <li>{@link #CE} —— 编译失败（仅编译型语言；{@code compileMessage} 携带 g++/javac 报错）</li>
 *   <li>{@link #RE} —— 运行时错误（非零退出码 / 被信号杀死，如段错误）</li>
 *   <li>{@link #TLE} —— 超时</li>
 *   <li>{@link #MLE} —— 内存超限（cgroup OOM 强杀）</li>
 *   <li>{@link #SE} —— 判题机内部错误（isolate 故障等，非用户问题）</li>
 * </ul>
 */
public enum RunStatus {
    /** 正常结束（退出码 0） */
    OK,
    /** 编译失败 */
    CE,
    /** 运行时错误 */
    RE,
    /** 超时 */
    TLE,
    /** 内存超限 */
    MLE,
    /** 系统错误（判题机自身故障） */
    SE
}
