package com.ojtime.judge.interactive;

import com.ojtime.judge.enums.JudgeStatus;

/**
 * 交互题（{@code type=interactive}）判题支持（纯逻辑，零外部依赖）。
 *
 * <p><b>运行模型（testlib 风格）</b>：每测试点在 isolate 沙箱内运行一个内置的
 * <b>运行器</b>（{@link #RUNNER_SOURCE}），由它把「交互器(interactor)」与「选手程序」
 * 用两根管道交叉连起来：</p>
 * <pre>
 *   交互器 stdout ──▶ 选手 stdin
 *   选手   stdout ──▶ 交互器 stdin
 * </pre>
 * <p>交互器以 {@code interactor <input_file>} 形式被运行器启动（问题输入从 argv[1] 读取），
 * 与选手的全部通信都走 stdin/stdout，因此交互器无需自己 fork/建管道，语言无关。</p>
 *
 * <p><b>交互器退出码约定</b>（写入题面与文档）：</p>
 * <ul>
 *   <li>{@code 0} = 通过（AC）</li>
 *   <li>{@code 1} = 答案错误（WA）</li>
 *   <li>{@code 3} = 题目配置/数据异常（判 SE，系统错误，非选手问题）</li>
 * </ul>
 * <p>其它非 0 退出码一律视为 WA。交互器若被信号杀死，判 SE（题目配置问题）。</p>
 *
 * <p><b>运行器退出码 → 判题状态</b>（见 {@link #mapRunnerExitCode(int)}）：
 * 0=AC、1=WA、2=RE（选手异常）、3=SE（交互器/内部错误）。沙箱内核还额外把
 * isolate 的 OOM/超时信号映射为 MLE/TLE（与普通题一致）。</p>
 */
public final class InteractiveJudge {

    private InteractiveJudge() {
    }

    /**
     * 运行器退出码 → 单点判题状态。
     *
     * @param code 运行器退出码（isolate meta 的 exitcode）
     * @return AC/WA/RE/SE（未知码归 SE，宁可报系统错误也不误判选手）
     */
    public static JudgeStatus mapRunnerExitCode(int code) {
        return switch (code) {
            case 0 -> JudgeStatus.AC;
            case 1 -> JudgeStatus.WA;
            case 2 -> JudgeStatus.RE;
            default -> JudgeStatus.SE;
        };
    }

    /** 单点默认信息文案（交互器未输出任何信息时使用）。 */
    public static String defaultMessage(JudgeStatus status) {
        return switch (status) {
            case AC -> "答案正确";
            case WA -> "答案错误";
            case RE -> "运行时错误";
            case TLE -> "超时";
            case MLE -> "内存超限";
            case SE -> "系统错误";
            default -> null;
        };
    }

    /**
     * 交互题内置运行器源码（C++）。判题时写入沙箱内编译一次。
     *
     * <p>用法 {@code runner <interactor> <input_file> <solution_cmd> [args...]}：
     * 建立两根管道，分别 fork+exec 交互器与选手程序，父进程关闭所有管道端后
     * 等待两者结束，按退出码协议返回判定（0=AC 1=WA 2=RE 3=SE）。</p>
     */
    public static final String RUNNER_SOURCE = """
            // OJTime 交互题运行器（judge-core 内置，判题时编译）。
            // 用法: runner <interactor> <input_file> <solution_cmd> [args...]
            // 退出码: 0=AC 1=WA 2=RE(选手异常) 3=SE(交互器/内部错误)
            #include <cstdio>
            #include <cstdlib>
            #include <unistd.h>
            #include <sys/wait.h>

            int main(int argc, char** argv) {
                if (argc < 4) { fprintf(stderr, "runner: usage: runner <interactor> <input> <solution...>\\n"); return 3; }
                const char* interactor = argv[1];
                const char* input = argv[2];
                int pA[2], pB[2];
                if (pipe(pA) != 0 || pipe(pB) != 0) { perror("pipe"); return 3; }
                // pA: interactor.stdout -> solution.stdin
                // pB: solution.stdout -> interactor.stdin
                pid_t pi = fork();
                if (pi < 0) { perror("fork"); return 3; }
                if (pi == 0) {
                    dup2(pA[1], 1); dup2(pB[0], 0);
                    close(pA[0]); close(pA[1]); close(pB[0]); close(pB[1]);
                    char* cargv[3];
                    cargv[0] = (char*)interactor; cargv[1] = (char*)input; cargv[2] = 0;
                    execv(interactor, cargv);
                    perror("execv interactor"); _exit(127);
                }
                pid_t ps = fork();
                if (ps < 0) { perror("fork"); return 3; }
                if (ps == 0) {
                    dup2(pB[1], 1); dup2(pA[0], 0);
                    close(pA[0]); close(pA[1]); close(pB[0]); close(pB[1]);
                    execvp(argv[3], &argv[3]);
                    perror("execvp solution"); _exit(127);
                }
                close(pA[0]); close(pA[1]); close(pB[0]); close(pB[1]);
                int sti = 0, sts = 0, reaped = 0;
                while (reaped < 2) {
                    int st; pid_t w = wait(&st);
                    if (w < 0) break;
                    if (w == pi) { sti = st; reaped++; }
                    else if (w == ps) { sts = st; reaped++; }
                }
                int is = WIFSIGNALED(sti), ss = WIFSIGNALED(sts);
                int ic = WIFEXITED(sti) ? WEXITSTATUS(sti) : -1;
                int sc = WIFEXITED(sts) ? WEXITSTATUS(sts) : -1;
                fprintf(stderr, "runner: interactor_exit=%d signaled=%d solution_exit=%d signaled=%d\\n", ic, is, sc, ss);
                if (is || ic == 127 || ic == 3) return 3;   // 交互器崩溃/无法启动/显式题目错误 -> SE
                if (ss) return 2;                            // 选手被信号杀死 -> RE
                if (ic == 0) return sc != 0 ? 2 : 0;         // 交互器判通过；选手未正常退出则 RE
                return 1;                                     // 交互器判错误答案 -> WA
            }
            """;
}
