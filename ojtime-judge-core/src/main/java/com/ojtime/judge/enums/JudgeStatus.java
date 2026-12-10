package com.ojtime.judge.enums;

/**
 * 判题状态枚举。
 *
 * <p>与数据库 record.status 字段取值一一对应：
 * WAITING / COMPILING / JUDGING / AC / WA / PE / TLE / MLE / RE / CE / SE。</p>
 *
 * <p>其中前三者为过程态（提交排队、编译中、运行中），
 * 其余为终态（判题结论）。judge-core 只产生终态。</p>
 */
public enum JudgeStatus {
    /** 等待判题（队列中） */
    WAITING,
    /** 正在编译 */
    COMPILING,
    /** 正在运行测试点 */
    JUDGING,
    /** 答案正确 */
    AC,
    /** 答案错误 */
    WA,
    /** 格式错误（Presentation Error）：testlib checker 判定为 _pe 时使用 */
    PE,
    /** 超时 */
    TLE,
    /** 内存超限 */
    MLE,
    /** 运行时错误 */
    RE,
    /** 编译错误 */
    CE,
    /** 系统错误（判题机自身故障，非学生问题） */
    SE;

    /**
     * 判断是否为终态。
     *
     * @return true 表示该状态是判题最终结论
     */
    public boolean isFinal() {
        return this == AC || this == WA || this == PE || this == TLE
                || this == MLE || this == RE || this == CE || this == SE;
    }
}
