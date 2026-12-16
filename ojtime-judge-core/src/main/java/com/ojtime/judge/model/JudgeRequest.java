package com.ojtime.judge.model;

import com.ojtime.judge.score.SubtaskConfig;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;

/**
 * 一次判题请求。
 *
 * <p>字段形状对齐 04 文档接口约定，可补充非破坏性字段。</p>
 */
public class JudgeRequest {

    /** 语言标识：cpp / python / java（阶段 6 起支持多语言，别名见 {@code Languages} 工厂） */
    private String language;

    /** 学生源码（源文件完整文本） */
    private String sourceCode;

    /** 测试数据目录，含 1.in / 1.out / 2.in / 2.out ... */
    private Path dataDir;

    /** 单测试点时间限制，单位毫秒 */
    private int timeLimitMs;

    /** 单测试点内存限制，单位 KB（真正物理限制，映射 isolate --cg-mem） */
    private int memoryLimitKb;

    /** 输出比对器类型：diff / spj（diff 默认文本比对，spj 运行题目自带 checker） */
    private String checkerType;

    /** SPJ checker 源码文件路径（仅 checkerType=spj 时使用），主机侧绝对/相对路径 */
    private Path spjPath;

    /**
     * 交互题交互器源码文件路径（仅 checkerType=interactive 时使用），主机侧绝对/相对路径。
     * 约定为 C++ 源文件（.cpp），判题时在 isolate 内编译一次后运行。
     */
    private Path interactorPath;

    /**
     * 函数式交互题（grader）的 grader 源码文件路径（仅 checkerType=grader 时使用），主机侧绝对/相对路径。
     * 约定为 C++ 源文件（如 cake_grader.cpp），含 main 函数，调用选手实现的函数。
     */
    private Path graderPath;

    /**
     * 函数式交互题的头文件目录（仅 checkerType=grader/scorer 时使用），主机侧绝对/相对路径。
     * 该目录下所有 .h 文件会被拷贝到编译箱，与 grader 和选手代码一起编译。
     */
    private Path graderHeaderDir;

    /**
     * 外部评分器（scorer）源码文件路径（仅 checkerType=scorer 时使用），主机侧绝对/相对路径。
     * 约定为 C++ 源文件（如 e_cake.cpp），读 argv[1]=input argv[2]=output argv[3]=answer，
     * 把得分（×10）写入 /tmp/_eval.score 第二行。
     */
    private Path scorerPath;

    /**
     * C++ 编译标准（如 {@code c++17}）；{@code null}/空 = 不传 {@code -std}，沿用 g++ 默认。
     * 仅对 language=cpp 生效，其他语言忽略。
     */
    private String cppStd;

    /** C++ 是否开启 {@code -O2}；{@code null} = 默认开启（兼容历史行为）。仅对 cpp 生效。 */
    private Boolean cppOptimize;

    /**
     * 题目总分（默认 100）。未显式设置每点分数时，用于把总分按规则平均分配到各测试点
     * （余数给后点，见 {@code com.ojtime.judge.score.CaseScoreAllocator}）。
     */
    private int totalScore = 100;

    /**
     * 显式设置的各测试点满分（可选；长度须等于测试点个数，null 或长度不符则回退到按
     * {@link #totalScore} 分配）。显式设置时不要求总和等于总分。
     */
    private List<Integer> caseScores;

    /**
     * 子任务分组配置（阶段66，可选）。为 null / 空时完全走阶段62 的「按测试点给分」
     * 默认逻辑；非空时题目得分 = Σ 各已计分子任务得分（见 {@code com.ojtime.judge.score.SubtaskScorer}）。
     */
    private List<SubtaskConfig> subtasks;

    /**
     * 比赛模式（备赛状态）题目编号：非空时启用比赛模式判题，
     * 即测试数据以 {@code <pid>.in / <pid>.out} 命名读写（匹配代码中的 freopen），
     * 而非走 isolate 的 --stdin / --stdout 管道。
     *
     * <p>例如 pid="T0060" 时，每个测试点的输入被命名为 {@code T0060.in}，
     * 程序运行后从 {@code T0060.out} 读取输出进行比对。</p>
     */
    private String contestModePid;

    // ---- checker 运行参数（SPJ / testlib / scorer 通用）----

    /** checker 运行时限（秒）；<=0 时用默认 {@link #DEFAULT_CHECKER_TIME_S}。 */
    private int checkerTimeS;

    /** checker 墙钟时限（秒）；<=0 时用默认 {@link #DEFAULT_CHECKER_WALL_S}。 */
    private int checkerWallS;

    /** checker 内存上限（KB，--cg-mem）；<=0 时用默认 {@link #DEFAULT_CHECKER_MEM_KB}。 */
    private int checkerMemKb;

    /** checker 进程数上限；<=0 时用默认 {@link #DEFAULT_CHECKER_PROCESSES}。 */
    private int checkerProcesses;

    /** checker 输出消息最大长度；<=0 时用默认 {@link #DEFAULT_CHECKER_MSG_MAX}。 */
    private int checkerMsgMax;

    // ---- 交互题参数 ----

    /** 交互题内存余量（KB，叠加到题面内存限制）；<=0 时用默认 {@link #DEFAULT_INTERACTIVE_MEM_MARGIN_KB}。 */
    private int interactiveMemMarginKb;

    /** 交互题额外进程数；<=0 时用默认 {@link #DEFAULT_INTERACTIVE_PROCESSES_EXTRA}。 */
    private int interactiveProcessesExtra;

    /** exec 子进程输出上限（字节）；<=0 时用默认 {@link #DEFAULT_EXEC_OUTPUT_LIMIT_BYTES}。 */
    private int execOutputLimitBytes;

    /** 动态输出上限因子（答案大小 × 该因子 = 该点输出上限）；<=0 时用默认 {@link #DEFAULT_DYNAMIC_FACTOR}。 */
    private int dynamicFactor;

    /** 动态输出读截断下限（字节）；<=0 时用默认 {@link #DEFAULT_MIN_READ_LIMIT_BYTES}。 */
    private int minReadLimitBytes;

    /** 动态输出 fsize 下限（KB）；<=0 时用默认 {@link #DEFAULT_FSIZE_FLOOR_KB}。 */
    private int fsizeFloorKb;

    /**
     * 时限宽容系数（抗抖动）：倍率宽限 = 题面时限 × 该系数。默认 1.0（不放大）。
     * <=0 视为 1.0。仅作用于时间，不影响内存。
     */
    private double toleranceFactor = 1.0;

    /** 按题面时限计算的额外宽限比例（整数百分比，0 表示关闭）。 */
    private int timeGracePercent;

    /**
     * 单点重试上限。内存超限最多重试该次数，墙钟超时最多重试一次，CPU 超时直接采用结果。
     * 默认 2。0 = 不重试。
     */
    private int retryCount = 2;

    /** 提交 ID，用于关联逐点判题日志。 */
    private Long recordId;

    /** Optional non-blocking handoff to an idle judge worker. */
    private Predicate<Runnable> spareWorker;

    public JudgeRequest() {
    }

    public JudgeRequest(String language, String sourceCode, Path dataDir,
                        int timeLimitMs, int memoryLimitKb, String checkerType) {
        this(language, sourceCode, dataDir, timeLimitMs, memoryLimitKb, checkerType, null);
    }

    public JudgeRequest(String language, String sourceCode, Path dataDir,
                        int timeLimitMs, int memoryLimitKb, String checkerType, Path spjPath) {
        this(language, sourceCode, dataDir, timeLimitMs, memoryLimitKb, checkerType, spjPath, null, null);
    }

    public JudgeRequest(String language, String sourceCode, Path dataDir,
                        int timeLimitMs, int memoryLimitKb, String checkerType, Path spjPath,
                        String cppStd, Boolean cppOptimize) {
        this.language = language;
        this.sourceCode = sourceCode;
        this.dataDir = dataDir;
        this.timeLimitMs = timeLimitMs;
        this.memoryLimitKb = memoryLimitKb;
        this.checkerType = checkerType;
        this.spjPath = spjPath;
        this.cppStd = cppStd;
        this.cppOptimize = cppOptimize;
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

    public Path getDataDir() {
        return dataDir;
    }

    public void setDataDir(Path dataDir) {
        this.dataDir = dataDir;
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

    public String getCheckerType() {
        return checkerType;
    }

    public void setCheckerType(String checkerType) {
        this.checkerType = checkerType;
    }

    public Path getSpjPath() {
        return spjPath;
    }

    public void setSpjPath(Path spjPath) {
        this.spjPath = spjPath;
    }

    public Path getInteractorPath() {
        return interactorPath;
    }

    public void setInteractorPath(Path interactorPath) {
        this.interactorPath = interactorPath;
    }

    public Path getGraderPath() {
        return graderPath;
    }

    public void setGraderPath(Path graderPath) {
        this.graderPath = graderPath;
    }

    public Path getGraderHeaderDir() {
        return graderHeaderDir;
    }

    public void setGraderHeaderDir(Path graderHeaderDir) {
        this.graderHeaderDir = graderHeaderDir;
    }

    public Path getScorerPath() {
        return scorerPath;
    }

    public void setScorerPath(Path scorerPath) {
        this.scorerPath = scorerPath;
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

    public int getTotalScore() {
        return totalScore;
    }

    public void setTotalScore(int totalScore) {
        this.totalScore = totalScore;
    }

    public List<Integer> getCaseScores() {
        return caseScores;
    }

    public void setCaseScores(List<Integer> caseScores) {
        this.caseScores = caseScores;
    }

    public List<SubtaskConfig> getSubtasks() {
        return subtasks;
    }

    public void setSubtasks(List<SubtaskConfig> subtasks) {
        this.subtasks = subtasks;
    }

    public String getContestModePid() {
        return contestModePid;
    }

    public void setContestModePid(String contestModePid) {
        this.contestModePid = contestModePid;
    }

    /** checker 运行时限（秒）；未设置时返回默认 5s。 */
    public int getCheckerTimeS() {
        return checkerTimeS > 0 ? checkerTimeS : DEFAULT_CHECKER_TIME_S;
    }

    public void setCheckerTimeS(int checkerTimeS) {
        this.checkerTimeS = checkerTimeS;
    }

    /** checker 墙钟时限（秒）；未设置时返回默认 11s。 */
    public int getCheckerWallS() {
        return checkerWallS > 0 ? checkerWallS : DEFAULT_CHECKER_WALL_S;
    }

    public void setCheckerWallS(int checkerWallS) {
        this.checkerWallS = checkerWallS;
    }

    /** checker 内存上限（KB）；未设置时返回默认 256MB。 */
    public int getCheckerMemKb() {
        return checkerMemKb > 0 ? checkerMemKb : DEFAULT_CHECKER_MEM_KB;
    }

    public void setCheckerMemKb(int checkerMemKb) {
        this.checkerMemKb = checkerMemKb;
    }

    /** checker 进程数上限；未设置时返回默认 10。 */
    public int getCheckerProcesses() {
        return checkerProcesses > 0 ? checkerProcesses : DEFAULT_CHECKER_PROCESSES;
    }

    public void setCheckerProcesses(int checkerProcesses) {
        this.checkerProcesses = checkerProcesses;
    }

    /** checker 输出消息最大长度；未设置时返回默认 500。 */
    public int getCheckerMsgMax() {
        return checkerMsgMax > 0 ? checkerMsgMax : DEFAULT_CHECKER_MSG_MAX;
    }

    public void setCheckerMsgMax(int checkerMsgMax) {
        this.checkerMsgMax = checkerMsgMax;
    }

    /** 交互题内存余量（KB）；未设置时返回默认 64MB。 */
    public int getInteractiveMemMarginKb() {
        return interactiveMemMarginKb > 0 ? interactiveMemMarginKb : DEFAULT_INTERACTIVE_MEM_MARGIN_KB;
    }

    public void setInteractiveMemMarginKb(int interactiveMemMarginKb) {
        this.interactiveMemMarginKb = interactiveMemMarginKb;
    }

    /** 交互题额外进程数；未设置时返回默认 8。 */
    public int getInteractiveProcessesExtra() {
        return interactiveProcessesExtra > 0 ? interactiveProcessesExtra : DEFAULT_INTERACTIVE_PROCESSES_EXTRA;
    }

    public void setInteractiveProcessesExtra(int interactiveProcessesExtra) {
        this.interactiveProcessesExtra = interactiveProcessesExtra;
    }

    /** exec 子进程输出上限（字节）；未设置时返回默认 8MB。 */
    public int getExecOutputLimitBytes() {
        return execOutputLimitBytes > 0 ? execOutputLimitBytes : DEFAULT_EXEC_OUTPUT_LIMIT_BYTES;
    }

    public void setExecOutputLimitBytes(int execOutputLimitBytes) {
        this.execOutputLimitBytes = execOutputLimitBytes;
    }

    /** 动态输出上限因子；未设置时返回默认 2。 */
    public int getDynamicFactor() {
        return dynamicFactor > 0 ? dynamicFactor : DEFAULT_DYNAMIC_FACTOR;
    }

    public void setDynamicFactor(int dynamicFactor) {
        this.dynamicFactor = dynamicFactor;
    }

    /** 动态输出读截断下限（字节）；未设置时返回默认 1MB。 */
    public int getMinReadLimitBytes() {
        return minReadLimitBytes > 0 ? minReadLimitBytes : DEFAULT_MIN_READ_LIMIT_BYTES;
    }

    public void setMinReadLimitBytes(int minReadLimitBytes) {
        this.minReadLimitBytes = minReadLimitBytes;
    }

    /** 动态输出 fsize 下限（KB）；未设置时返回默认 128MB。 */
    public int getFsizeFloorKb() {
        return fsizeFloorKb > 0 ? fsizeFloorKb : DEFAULT_FSIZE_FLOOR_KB;
    }

    public void setFsizeFloorKb(int fsizeFloorKb) {
        this.fsizeFloorKb = fsizeFloorKb;
    }

    /**
     * 时限宽容系数（抗抖动）：倍率宽限 = 题面时限 × 该系数。
     * 读取时 <=0 回退为 1.0（不放大）。仅作用于时间，不影响内存。
     */
    public double getToleranceFactor() {
        return toleranceFactor > 0 ? toleranceFactor : 1.0;
    }

    public void setToleranceFactor(double toleranceFactor) {
        this.toleranceFactor = toleranceFactor;
    }

    public void setTimeGracePercent(int timeGracePercent) {
        this.timeGracePercent = timeGracePercent;
    }

    /** 单点 CPU 时限为倍率宽限时限加上按原题面计算的额外宽限。 */
    public int effectiveTimeLimitMs() {
        long scaledLimitMs = Math.round(timeLimitMs * getToleranceFactor());
        if (timeGracePercent <= 0) {
            return (int) scaledLimitMs;
        }
        long graceMs = Math.round(timeLimitMs * (timeGracePercent / 100.0));
        return (int) (scaledLimitMs + Math.clamp(graceMs, 10L, 100L));
    }

    /**
     * 单点重试上限（实际重试次数还取决于超限类型）。
     * 读取时 <0 回退为 0。
     */
    public int getRetryCount() {
        return retryCount > 0 ? retryCount : 0;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public Predicate<Runnable> getSpareWorker() {
        return spareWorker;
    }

    public void setSpareWorker(Predicate<Runnable> spareWorker) {
        this.spareWorker = spareWorker;
    }

    public Long getRecordId() {
        return recordId;
    }

    public void setRecordId(Long recordId) {
        this.recordId = recordId;
    }

    /** 时限宽容系数默认值（1.0 = 不放大）。 */
    public static final double DEFAULT_TOLERANCE_FACTOR = 1.0;

    /** TLE/MLE 智能重试次数默认值（2 = 最多额外重试 2 次）。 */
    public static final int DEFAULT_RETRY_COUNT = 2;

    /** checker 运行时限默认值（秒）。 */
    public static final int DEFAULT_CHECKER_TIME_S = 5;

    /** checker 墙钟时限默认值（秒）。 */
    public static final int DEFAULT_CHECKER_WALL_S = 11;

    /** checker 内存上限默认值（KB，--cg-mem）。 */
    public static final int DEFAULT_CHECKER_MEM_KB = 262144;

    /** checker 进程数上限默认值。 */
    public static final int DEFAULT_CHECKER_PROCESSES = 10;

    /** checker 输出消息最大长度默认值。 */
    public static final int DEFAULT_CHECKER_MSG_MAX = 500;

    /** 交互题内存余量默认值（KB）。 */
    public static final int DEFAULT_INTERACTIVE_MEM_MARGIN_KB = 65536;

    /** 交互题额外进程数默认值。 */
    public static final int DEFAULT_INTERACTIVE_PROCESSES_EXTRA = 8;

    /** exec 子进程输出上限默认值（字节）。 */
    public static final int DEFAULT_EXEC_OUTPUT_LIMIT_BYTES = 8 * 1024 * 1024;

    /** 动态输出上限因子默认值。 */
    public static final int DEFAULT_DYNAMIC_FACTOR = 2;

    /** 动态输出读截断下限默认值（字节）。 */
    public static final int DEFAULT_MIN_READ_LIMIT_BYTES = 1024 * 1024;

    /** 动态输出 fsize 下限默认值（KB）。 */
    public static final int DEFAULT_FSIZE_FLOOR_KB = 128 * 1024;
}
