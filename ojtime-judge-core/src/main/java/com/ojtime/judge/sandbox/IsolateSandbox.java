package com.ojtime.judge.sandbox;

import com.ojtime.judge.checker.DiffChecker;
import com.ojtime.judge.checker.StreamDiffChecker;
import com.ojtime.judge.enums.JudgeStatus;
import com.ojtime.judge.enums.RunStatus;
import com.ojtime.judge.interactive.InteractiveJudge;
import com.ojtime.judge.language.CppLanguage;
import com.ojtime.judge.language.Language;
import com.ojtime.judge.language.Languages;
import com.ojtime.judge.model.CaseResult;
import com.ojtime.judge.model.CompileOptions;
import com.ojtime.judge.model.JudgeRequest;
import com.ojtime.judge.model.JudgeResult;
import com.ojtime.judge.model.RunRequest;
import com.ojtime.judge.model.RunResult;
import com.ojtime.judge.score.CaseScoreAllocator;
import com.ojtime.judge.score.SubtaskConfig;
import com.ojtime.judge.score.SubtaskScorer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * isolate 沙箱封装：judge-core 的核心判题实现。
 *
 * <p><b>多语言（阶段 6）</b>：支持 C++ / Python / Java，语言差异封装在
 * {@code com.ojtime.judge.language} 包（{@link Languages} 工厂解析），
 * 沙箱内核只按 {@link Language} 接口走「写源码 → 编译(可选) → 运行」。</p>
 *
 * <p>流程（严格照 05 实测记录）：
 * <ol>
 *   <li>分配 boxId（阶段 1 固定 0，保留参数便于以后并发），执行 {@code isolate --cg --init -b N}</li>
 *   <li>把学生源码写入<b>编译箱</b>（compileBox），按语言（{@link Languages}）编译；
 *       解释型语言（Python）跳过编译箱，源码直接写入运行箱</li>
 *   <li>编译 meta 失败 → CE（保存 compile.err 到 compilerMessage；仅编译型语言）</li>
 *   <li>编译产物复制到<b>全新运行箱</b>（runBox），逐测试点运行（参数照 05），解析 meta 映射状态</li>
 *   <li>整题汇总：全 AC 才 AC，否则取最坏（CE 直接 CE）</li>
 * </ol>
 * try/finally 保证各箱的 {@code isolate --cg --cleanup -b N} 一定执行，防止 box 泄漏。</p>
 *
 * <p><b>SPJ 特判（阶段 5）</b>：当 {@code checkerType=spj} 时，除上述学生编译/运行外，还会：
 * <ol>
 *   <li>把题目自带 checker 源码（{@link JudgeRequest#getSpjPath()}）拷入<b>独立 checker 箱</b>编译一次；
 *       编译失败 → SE（题目配置错误，非学生问题）。</li>
 *   <li>每个测试点：学生程序在运行箱跑完拿到输出后，在 checker 箱内运行
 *       {@code ./checker input.in output.out answer.out}，约定退出码 0=AC、非 0=WA，
 *       checker 的 stdout/stderr 前若干字符存入该点 message（截断防超长）。</li>
 *   <li><b>testlib.h 风格 checker（阶段67）</b>：若 checker 源码含 {@code #include "testlib.h"}，
 *       编译时自动拷入项目内置的 vendored {@code testlib.h}；运行时按 testlib 退出码语义判定：
 *       {@code _ok(0)}=AC、{@code _wa(1)}=WA、{@code _pe(2)}=PE、{@code _fail(3)}=SE、
 *       {@code _dirt(4)}=WA、{@code _points(5)/_partially(≥16)}=WA（暂不支持部分给分）。</li>
 *   <li>checker 运行限时/限内存（time 5s、cg-mem 256MB、processes 10）；
 *       checker 超时/OOM/被信号杀死/isolate 内部错 → SE（checker 故障，非学生 WA）。</li>
 * </ol></p>
 *
 * <p><b>内存统计语义（关键）</b>：学生程序与 checker 分别在<b>不同 box</b> 内运行，
 * 且编译/运行也分箱。学生程序上报的 memory_kb 取自学生运行箱的 {@code cg-mem}，
 * 只反映学生程序真实运行峰值，不包含 g++ 编译内存、也不包含 checker 内存。</p>
 *
 * <p><b>为什么编译 / 运行分箱（memory_kb 精确化）</b>：
 * isolate 的 {@code cg-mem} 读的是 cgroup {@code memory.peak}，同一 box 内多次
 * {@code --run} 不重置、会跨步累积。若编译与运行共用一个 box，g++ 编译峰值（约 40MB）
 * 会被带进运行步的 {@code cg-mem}。改为编译箱 + 全新运行箱后，运行箱 cgroup 从
 * {@code memory.peak=0} 起步，{@code cg-mem} 只反映学生程序真实运行峰值。</p>
 *
 * <p>说明：VPS 上 ubuntu 用户以 {@code sudo -n} 调用 isolate（isolate 二进制为
 * root:isolate 4750，普通用户不可直接执行）。所有命令统一通过 ProcessBuilder
 * 以 {@code sudo -n} 前缀执行。</p>
 */
public class IsolateSandbox {

    private static final System.Logger LOG = System.getLogger(IsolateSandbox.class.getName());

    /** sudo 可执行文件绝对路径 */
    private static final String SUDO = "/usr/bin/sudo";

    /** isolate 可执行文件绝对路径 */
    private static final String ISOLATE = "/usr/local/bin/isolate";

    /** box 根目录（对应 isolate 配置 box_root） */
    private static final String BOX_ROOT = "/var/local/lib/isolate";

    /** cat / cp 绝对路径（主机侧 sudo 调用） */
    private static final String CAT = "/usr/bin/cat";
    private static final String CP = "/usr/bin/cp";
    private static final String FIND = "/usr/bin/find";

    /** 编译步固定参数（05 文档） */
    private static final String COMPILE_ENV_PATH =
            "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";

    /** 运行步 PATH（05 文档） */
    private static final String RUN_ENV_PATH = "/usr/bin:/bin";

    /** checker 运行固定参数（阶段 5：time 5s / cg-mem 256MB / processes 10） */
    private static final String CHECKER_ENV_PATH = "/usr/bin:/bin";
    private static final int CHECKER_TIME_S = 5;
    private static final int CHECKER_WALL_S = 11;
    private static final int CHECKER_MEM_VIRT_KB = 524288;
    private static final int CHECKER_MEM_CG_KB = 262144;
    private static final int CHECKER_PROCESSES = 10;

    /** checker 输出（stdout+stderr）写入 message 的最大长度，防超长 */
    private static final int CHECKER_MSG_MAX = 500;

    /** checker 上传预检编译用的高位预留 box id（避免与判题箱 boxId*4 冲突） */
    private static final int CHECKER_VERIFY_BOX = 10000;

    /** 交互题：交互器/运行器运行时内存开销余量（KB，叠加到题面内存限制上作为 --cg-mem） */
    private static final int INTERACTIVE_MEM_MARGIN_KB = 65536;

    /** 交互题：在语言进程上限基础上额外放开的进程/线程数（运行器 + 交互器） */
    private static final int INTERACTIVE_PROCESSES_EXTRA = 8;

    /** checker 编译固定用 C++（题目自带 checker 约定为 C++ 源文件） */
    private static final Language CPP = new CppLanguage();

    /** exec 子进程输出读取上限（字节）：防无限输出撑爆堆。可配置，默认 8MB。 */
    private int execOutputLimitBytes = 8 * 1024 * 1024;

    // ---------------- testlib.h 风格 checker（阶段67） ----------------

    /** 内置 vendored testlib.h 的 classpath 资源路径（testlib 风格 checker 编译时拷入 checker 箱）。 */
    private static final String TESTLIB_RESOURCE = "/testlib/testlib.h";

    /** testlib.h 源码文本缓存（首次使用时从 classpath 读取，避免每点重复读）。 */
    private static volatile String testlibSourceCache;

    /** testlib 风格 checker 的判定退出码（testlib.h 定义：_ok=0/_wa=1/_pe=2/_fail=3/_dirt=4/_points=5/_partially=16+）。 */
    private static final int TESTLIB_OK = 0;
    private static final int TESTLIB_WA = 1;
    private static final int TESTLIB_PE = 2;
    private static final int TESTLIB_FAIL = 3;
    private static final int TESTLIB_DIRT = 4;
    private static final int TESTLIB_POINTS = 5;
    private static final int TESTLIB_PARTIALLY_BASE = 16;

    // ---------------- 自测运行（run-once，阶段59） ----------------

    /** 自测运行默认时限（毫秒）——站长要求 5 秒 */
    public static final int DEFAULT_RUN_TIME_LIMIT_MS = 5000;

    /** 自测运行默认内存上限（KB）——站长要求 256MB */
    public static final int DEFAULT_RUN_MEMORY_LIMIT_KB = 262144;

    /** 自测运行默认输出上限（字节）——站长要求 64KB，超出截断并标记 */
    public static final int DEFAULT_OUTPUT_LIMIT_BYTES = 64 * 1024;

    /**
     * 自测运行输出文件硬保护（KB）：程序写入总量超过该值会被 {@code RLIMIT_FSIZE}
     * 杀死（SIGXFSZ），防止死循环刷输出把磁盘写爆。取 8MB，远高于 64KB 截断阈值，
     * 正常自测不会触发。
     */
    private static final int RUN_FSIZE_GUARD_KB = 8192;

    /** 测试点文件名正则：N.in */
    private static final Pattern CASE_IN_PATTERN = Pattern.compile("^(\\d+)\\.in$");

    /** 标准答案预读上限（字节）：超过则不预读，走流式比对（防大答案爆堆）。 */
    private static final long ANS_PRELOAD_MAX_BYTES = 4L * 1024 * 1024;

    /** 输出比对器（默认 trim 模式 diff） */
    private final DiffChecker checker;
    private final int slotOffset;

    public IsolateSandbox() {
        this(new DiffChecker());
    }

    public IsolateSandbox(DiffChecker checker) {
        this(checker, 0);
    }

    /** 同机集成测试使用独立槽位，避免清理正在判题或自测的运行箱。 */
    IsolateSandbox(DiffChecker checker, int slotOffset) {
        this.checker = checker;
        this.slotOffset = slotOffset;
    }

    /**
     * 使用默认 boxId（0）判题。
     *
     * @param req 判题请求
     * @return 判题结果
     */
    public JudgeResult judge(JudgeRequest req) {
        return judge(req, 0);
    }

    /**
     * 判题入口。
     *
     * @param req   判题请求
     * @param boxId isolate box 编号（并发槽位，每槽位占 4 个箱：编译箱/运行箱/checker 箱/预留）
     * @return 判题结果（任何异常都汇总为 SE，绝不抛出）
     */
    public JudgeResult judge(JudgeRequest req, int boxId) {
        boxId += slotOffset;
        // 同步可配置的全局参数（热加载：每次判题取最新值）
        if (req != null && req.getExecOutputLimitBytes() > 0) {
            this.execOutputLimitBytes = req.getExecOutputLimitBytes();
        }
        // 交互题：走专用流程（多进程 + 双向管道），不进入普通/SPJ 单进程流程
        if (req != null && "interactive".equalsIgnoreCase(req.getCheckerType())) {
            return judgeInteractive(req, boxId);
        }
        // 函数式交互题（grader）：选手代码 + grader + 头文件一起编译链接，逐点运行，输出比对
        if (req != null && "grader".equalsIgnoreCase(req.getCheckerType())) {
            return judgeGrader(req, boxId);
        }
        // 函数式交互 + 外部评分器（scorer）：选手代码 + grader 编译链接，逐点运行，scorer 打分
        if (req != null && "scorer".equalsIgnoreCase(req.getCheckerType())) {
            return judgeScorer(req, boxId);
        }
        Path metaDir = null;
        // 编译箱与运行箱分开：运行箱的 cgroup memory.peak 从 0 起步，隔离编译内存
        // （见类注释）。checker 箱再次独立，隔离 checker 内存。boxId 是并发槽位，每槽位占 4 箱。
        int studentCompileBox = boxId * 4;
        int studentRunBox = boxId * 4 + 1;
        int checkerBox = boxId * 4 + 2;
        boolean compileInited = false;
        boolean runInited = false;
        boolean checkerInited = false;
        try {
            Language lang = validate(req);
            String srcName = lang.sourceFileName();
            String productName = lang.compileProductName();
            List<String> runCmd = lang.runCommand(productName, req.getMemoryLimitKb());
            metaDir = Files.createTempDirectory("ojtime-judge-");

            Path runBoxDir = Path.of(BOX_ROOT, String.valueOf(studentRunBox), "box");
            if (lang.needsCompile()) {
                // 1. 初始化编译箱 + 写入源码
                Path compileBoxDir = Path.of(BOX_ROOT, String.valueOf(studentCompileBox), "box");
                init(studentCompileBox);
                compileInited = true;
                writeSourceFile(req.getSourceCode(), metaDir, compileBoxDir, srcName);

                // 2. 编译学生程序（编译选项来自请求：C++ 的 -std / -O2 开关）
                MetaResult cmeta = compile(lang, studentCompileBox, metaDir.resolve("compile.meta"),
                        srcName, productName, req.compileOptions());
                if ("XX".equals(cmeta.getStatus())) {
                    // isolate 自身内部错误
                    return seResult("编译阶段 isolate 内部错误: " + cmeta.getMessage());
                }
                if (!(cmeta.getStatus().isEmpty() && cmeta.getExitCode() == 0)) {
                    // 编译错误 CE
                    String err = readBoxFile(compileBoxDir, "compile.err");
                    return ceResult(err, cmeta);
                }

                // 3. 初始化全新运行箱，把编译产物复制进去
                //    （cp 直接在两箱之间拷贝产物，运行箱 cgroup 全新 → memory.peak 从 0 开始）
                init(studentRunBox);
                runInited = true;
                populateRunBox(runBoxDir, metaDir, compileBoxDir, lang, req);
            } else {
                init(studentRunBox);
                runInited = true;
                populateRunBox(runBoxDir, metaDir, null, lang, req);
            }

            // 4. SPJ：编译题目自带 checker（一次），失败判 SE（题目配置错误，非学生问题）
            boolean spj = "spj".equalsIgnoreCase(req.getCheckerType());
            // testlib.h 风格 checker：编译时拷入 vendored testlib.h，运行时按 testlib 退出码判定（含 PE）
            boolean testlibChecker = false;
            Path checkerBoxDir = null;
            if (spj) {
                Path checkerSrc = req.getSpjPath();
                if (checkerSrc == null || !Files.isRegularFile(checkerSrc)) {
                    return seResult("SPJ checker 源码不存在: " + checkerSrc);
                }
                checkerBoxDir = Path.of(BOX_ROOT, String.valueOf(checkerBox), "box");
                init(checkerBox);
                checkerInited = true;
                sudoCp(checkerSrc, checkerBoxDir.resolve("checker.cpp"));
                // 检测是否为 testlib 风格（含 #include "testlib.h"），是则随包提供 vendored testlib.h
                String checkerSource = Files.readString(checkerSrc, StandardCharsets.UTF_8);
                testlibChecker = isTestlibChecker(checkerSource);
                if (testlibChecker) {
                    String tl = testlibSource();
                    if (tl == null) {
                        return seResult("内置 testlib.h 缺失，无法编译 testlib 风格 checker");
                    }
                    writeSourceFile(tl, metaDir, checkerBoxDir, "testlib.h");
                }
                MetaResult chkMeta = compile(CPP, checkerBox, metaDir.resolve("checker-compile.meta"),
                        "checker.cpp", "checker");
                if ("XX".equals(chkMeta.getStatus())) {
                    return seResult("checker 编译阶段 isolate 内部错误: " + chkMeta.getMessage());
                }
                if (!(chkMeta.getStatus().isEmpty() && chkMeta.getExitCode() == 0)) {
                    String err = readBoxFile(checkerBoxDir, "compile.err");
                    return seResult("checker 编译失败（题目配置错误）: " + err);
                }
            }

            // 5. 发现测试点
            List<TestCase> cases = discoverCases(req.getDataDir());
            if (cases.isEmpty()) {
                return seResult("测试数据目录没有找到任何 N.in 测试点: " + req.getDataDir());
            }

            // 6. 逐测试点运行（学生程序在运行箱，SPJ 的 checker 在 checker 箱）
            int[] caseScores = resolveCaseScores(req, cases.size());
            Path sharedMetaDir = metaDir;
            Path compileDir = lang.needsCompile() ? Path.of(BOX_ROOT, String.valueOf(studentCompileBox), "box") : null;
            Path finalCheckerDir = checkerBoxDir;
            boolean finalTestlibChecker = testlibChecker;
            int spareBox = boxId * 4 + 3;
            Runnable reinitRunBox = () -> resetRunBox(studentRunBox, runBoxDir, sharedMetaDir,
                    compileDir, lang, req);
            boolean parallel = "diff".equalsIgnoreCase(req.getCheckerType()) && req.getSpareWorker() != null;
            List<CaseResult> results = CaseExecution.run(cases.size(), i -> {
                if (parallel && i > 0) {
                    // A pilot case has the same clean starting state on either worker.
                    reinitRunBox.run();
                }
                return runCaseWithRetry(studentRunBox, runBoxDir, checkerBox, finalCheckerDir,
                        sharedMetaDir, req, cases.get(i), spj, finalTestlibChecker, runCmd, lang, reinitRunBox);
            }, i -> runSpareCase(spareBox, sharedMetaDir, compileDir, req, cases.get(i), runCmd, lang),
                    parallel ? req.getSpareWorker() : null);

            // 7. 汇总（按测试点给分：AC 得该点满分，其余 0；配置了子任务则按子任务分组计分）
            return aggregate(results, caseScores, req.getSubtasks());

        } catch (Exception e) {
            return seResult("判题异常: " + e);
        } finally {
            if (checkerInited) {
                cleanup(checkerBox);
            }
            if (runInited) {
                cleanup(studentRunBox);
            }
            if (compileInited) {
                cleanup(studentCompileBox);
            }
            if (metaDir != null) {
                deleteQuietly(metaDir);
            }
        }
    }

    // ------------------------------------------------------------------
    // 自测运行（run-once，阶段59）
    // ------------------------------------------------------------------

    /**
     * 自测运行（阶段59）：编译（编译型语言）+ 用给定 stdin 运行一次，原样取回 stdout/stderr。
     *
     * <p>复用与正式判题<b>完全相同</b>的 isolate 沙箱与语言/编译配置（编译箱/运行箱分离、
     * 同一套 {@link Language} 编译运行命令、同一套 isolate 资源限制），只是
     * <b>不做 diff/checker 比对、不落库</b>。箱位与正式判题调度器（boxId=0）错开，
     * 由调用方指定并发槽位。</p>
     *
     * <p>输出截断：stdout/stderr 最多读取 {@code outputLimitBytes} 字节（默认 64KB），
     * 超出则截断并在 {@link RunResult#isTruncated()} 标记，绝不把海量输出读进内存。</p>
     *
     * @param req   自测请求（语言/源码/输入 + 时限/内存/输出上限 + C++ 编译选项）
     * @param boxId isolate box 并发槽位（每槽位占 2 箱：编译箱、运行箱）
     * @return 运行结果（任何异常都汇总为 SE，绝不抛出）
     */
    public RunResult run(RunRequest req, int boxId) {
        boxId += slotOffset;
        Path metaDir = null;
        int compileBox = boxId * 4;
        int runBox = boxId * 4 + 1;
        boolean compileInited = false;
        boolean runInited = false;
        try {
            Language lang = validateRun(req);
            int timeLimitMs = req.getTimeLimitMs() > 0 ? req.getTimeLimitMs() : DEFAULT_RUN_TIME_LIMIT_MS;
            int memoryLimitKb = req.getMemoryLimitKb() > 0 ? req.getMemoryLimitKb() : DEFAULT_RUN_MEMORY_LIMIT_KB;
            int outputLimit = req.getOutputLimitBytes() > 0 ? req.getOutputLimitBytes() : DEFAULT_OUTPUT_LIMIT_BYTES;
            String srcName = lang.sourceFileName();
            String productName = lang.compileProductName();
            metaDir = Files.createTempDirectory("ojtime-selfrun-");
            Path runBoxDir = Path.of(BOX_ROOT, String.valueOf(runBox), "box");

            if (lang.needsCompile()) {
                // 1. 编译箱：写源码 → 编译（编译选项来自请求，与正式提交同源）
                Path compileBoxDir = Path.of(BOX_ROOT, String.valueOf(compileBox), "box");
                init(compileBox);
                compileInited = true;
                writeSourceFile(req.getSourceCode(), metaDir, compileBoxDir, srcName);
                MetaResult cmeta = compile(lang, compileBox, metaDir.resolve("compile.meta"),
                        srcName, productName, req.compileOptions());
                if ("XX".equals(cmeta.getStatus())) {
                    return runSe("编译阶段 isolate 内部错误: " + cmeta.getMessage());
                }
                if (!(cmeta.getStatus().isEmpty() && cmeta.getExitCode() == 0)) {
                    // 编译错误：CE，回传 g++/javac 报错
                    return new RunResult(RunStatus.CE, "", "", cmeta.getTimeMs(), 0,
                            readBoxFile(compileBoxDir, "compile.err"), false);
                }
                // 2. 运行箱：全新 cgroup（memory.peak 从 0 起），拷入编译产物
                init(runBox);
                runInited = true;
                String suffix = lang.compileProductSuffix();
                if (suffix == null || suffix.isEmpty()) {
                    sudoCp(compileBoxDir.resolve(productName), runBoxDir.resolve(productName));
                } else {
                    for (String name : listBoxFilesBySuffix(compileBoxDir, suffix)) {
                        sudoCp(compileBoxDir.resolve(name), runBoxDir.resolve(name));
                    }
                }
            } else {
                // 解释型语言：无编译箱，源码直接写入运行箱
                init(runBox);
                runInited = true;
                writeSourceFile(req.getSourceCode(), metaDir, runBoxDir, srcName);
            }

            // 3. 铺入 stdin（无输入写空文件）
            writeStringToBox(req.getInput() == null ? "" : req.getInput(), metaDir,
                    "selfrun_input.txt", runBoxDir.resolve("input.txt"));

            // 4. 运行一次（与正式判题同款 isolate 参数）
            int wallLimitMs = timeLimitMs * 2 + 1000;
            Path metaFile = metaDir.resolve("run.meta");
            List<String> cmd = new ArrayList<>();
            cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
            cmd.add("-b"); cmd.add(String.valueOf(runBox)); cmd.add("--cg");
            cmd.addAll(lang.extraDirArgs());
            cmd.add("--env=PATH=" + RUN_ENV_PATH);
            cmd.add("--run");
            cmd.add("--time=" + secondsFromMs(timeLimitMs));
            cmd.add("--wall-time=" + secondsFromMs(wallLimitMs));
            cmd.add("--mem=" + lang.runMemoryKb(memoryLimitKb));
            cmd.add("--cg-mem=" + memoryLimitKb);
            cmd.add("--processes=" + lang.runProcesses());
            cmd.add("--fsize=" + RUN_FSIZE_GUARD_KB);
            cmd.add("--stdin=input.txt");
            cmd.add("--stdout=output.txt");
            cmd.add("--stderr=error.txt");
            cmd.add("--meta=" + metaFile);
            cmd.add("--");
            cmd.addAll(lang.runCommand(productName, memoryLimitKb));
            exec(cmd);

            MetaResult meta = MetaResult.parse(sudoCat(metaFile));
            if (meta.getFields().isEmpty()) {
                // meta 为空说明 isolate 未正常产出结果（如参数非法/环境异常）
                return runSe("isolate 未产出 meta（运行环境异常）");
            }
            BoundedRead out = sudoCatBounded(runBoxDir.resolve("output.txt"), outputLimit);
            BoundedRead err = sudoCatBounded(runBoxDir.resolve("error.txt"), outputLimit);
            return new RunResult(mapRunStatus(meta), out.text, err.text,
                    meta.getTimeMs(), meta.getCgMemKb(), null, out.truncated || err.truncated);
        } catch (Exception e) {
            return runSe("自测运行异常: " + e);
        } finally {
            if (runInited) {
                cleanup(runBox);
            }
            if (compileInited) {
                cleanup(compileBox);
            }
            if (metaDir != null) {
                deleteQuietly(metaDir);
            }
        }
    }

    // ------------------------------------------------------------------
    // 交互题（interactive）
    // ------------------------------------------------------------------

    /**
     * 交互题判题：选手程序与题目交互器双向实时通信。
     *
     * <p>箱位（每槽位 4 箱，与普通题错开用途）：
     * <ul>
     *   <li>{@code boxId*4+0} 选手编译箱（仅编译型语言）</li>
     *   <li>{@code boxId*4+1} 交互运行箱（选手产物 + 交互器 + 运行器，同箱多进程）</li>
     *   <li>{@code boxId*4+2} 交互构建箱（编译交互器 + 运行器；与运行箱分开以隔离编译内存峰值）</li>
     * </ul>
     * 每测试点在运行箱内以 {@code ./runner ./interactor <input> <solution...>} 启动，
     * 运行器建立双向管道、按退出码给出判定。</p>
     */
    private JudgeResult judgeInteractive(JudgeRequest req, int boxId) {
        Path metaDir = null;
        int solCompileBox = boxId * 4;
        int runBox = boxId * 4 + 1;
        int buildBox = boxId * 4 + 2;
        boolean compileInited = false;
        boolean runInited = false;
        boolean buildInited = false;
        try {
            Language lang = validate(req);
            Path interactorSrc = req.getInteractorPath();
            if (interactorSrc == null || !Files.isRegularFile(interactorSrc)) {
                return seResult("交互器源码不存在: " + interactorSrc);
            }
            metaDir = Files.createTempDirectory("ojtime-interactive-");
            Path runBoxDir = Path.of(BOX_ROOT, String.valueOf(runBox), "box");
            String productName = lang.compileProductName();

            // 1. 选手程序（编译型先编译，解释型直接写入运行箱）
            if (lang.needsCompile()) {
                Path compileBoxDir = Path.of(BOX_ROOT, String.valueOf(solCompileBox), "box");
                init(solCompileBox);
                compileInited = true;
                writeSourceFile(req.getSourceCode(), metaDir, compileBoxDir, lang.sourceFileName());
                MetaResult cmeta = compile(lang, solCompileBox, metaDir.resolve("compile.meta"),
                        lang.sourceFileName(), productName, req.compileOptions());
                if ("XX".equals(cmeta.getStatus())) {
                    return seResult("编译阶段 isolate 内部错误: " + cmeta.getMessage());
                }
                if (!(cmeta.getStatus().isEmpty() && cmeta.getExitCode() == 0)) {
                    return ceResult(readBoxFile(compileBoxDir, "compile.err"), cmeta);
                }
            }

            // 2. 运行箱：铺选手程序（编译型拷产物，解释型写源码）
            init(runBox);
            runInited = true;
            if (lang.needsCompile()) {
                Path compileBoxDir = Path.of(BOX_ROOT, String.valueOf(solCompileBox), "box");
                String suffix = lang.compileProductSuffix();
                if (suffix == null || suffix.isEmpty()) {
                    sudoCp(compileBoxDir.resolve(productName), runBoxDir.resolve(productName));
                } else {
                    for (String name : listBoxFilesBySuffix(compileBoxDir, suffix)) {
                        sudoCp(compileBoxDir.resolve(name), runBoxDir.resolve(name));
                    }
                }
            } else {
                writeSourceFile(req.getSourceCode(), metaDir, runBoxDir, lang.sourceFileName());
            }

            // 3. 构建箱：编译交互器 + 运行器（均为 C++），产物拷入运行箱
            Path buildBoxDir = Path.of(BOX_ROOT, String.valueOf(buildBox), "box");
            init(buildBox);
            buildInited = true;
            sudoCp(interactorSrc, buildBoxDir.resolve("interactor.cpp"));
            writeStringToBox(InteractiveJudge.RUNNER_SOURCE, metaDir, "runner.cpp",
                    buildBoxDir.resolve("runner.cpp"));
            MetaResult im = compile(CPP, buildBox, metaDir.resolve("interactor.meta"), "interactor.cpp", "interactor");
            if ("XX".equals(im.getStatus())) {
                return seResult("交互器编译阶段 isolate 内部错误: " + im.getMessage());
            }
            if (!(im.getStatus().isEmpty() && im.getExitCode() == 0)) {
                return seResult("交互器编译失败（题目配置错误）: " + readBoxFile(buildBoxDir, "compile.err"));
            }
            MetaResult rm = compile(CPP, buildBox, metaDir.resolve("runner.meta"), "runner.cpp", "runner");
            if (!(rm.getStatus().isEmpty() && rm.getExitCode() == 0)) {
                return seResult("交互运行器编译失败（判题机内部错误）: " + readBoxFile(buildBoxDir, "compile.err"));
            }
            sudoCp(buildBoxDir.resolve("interactor"), runBoxDir.resolve("interactor"));
            sudoCp(buildBoxDir.resolve("runner"), runBoxDir.resolve("runner"));

            // 4. 测试点：交互题只需各 case 的 N.in（无 N.out）
            List<TestCase> cases = discoverInteractiveCases(req.getDataDir());
            if (cases.isEmpty()) {
                return seResult("测试数据目录没有找到任何 N.in 交互测试点: " + req.getDataDir());
            }

            // 5. 逐点运行
            List<String> runCmd = lang.runCommand(productName, req.getMemoryLimitKb());
            int[] caseScores = resolveCaseScores(req, cases.size());
            List<CaseResult> results = new ArrayList<>(cases.size());
            for (TestCase tc : cases) {
                results.add(runInteractiveCase(runBox, runBoxDir, metaDir, req, tc, runCmd, lang));
            }

            // 6. 汇总（与普通题一致：按测试点给分；配置了子任务则按子任务分组计分）
            return aggregate(results, caseScores, req.getSubtasks());

        } catch (Exception e) {
            return seResult("判题异常: " + e);
        } finally {
            if (buildInited) {
                cleanup(buildBox);
            }
            if (runInited) {
                cleanup(runBox);
            }
            if (compileInited) {
                cleanup(solCompileBox);
            }
            if (metaDir != null) {
                deleteQuietly(metaDir);
            }
        }
    }

    /**
     * 运行单个交互测试点：在运行箱内启动运行器（多进程 + 双向管道）。
     *
     * <p>判定优先级：OOM→MLE、TO→TLE、XX→SE、SG→SE（运行器被信号杀死），
     * 否则由运行器退出码定（0=AC 1=WA 2=RE 3=SE）。</p>
     */
    private CaseResult runInteractiveCase(int boxId, Path boxDir, Path metaDir, JudgeRequest req,
                                          TestCase tc, List<String> runCmd, Language lang) throws IOException {
        String inName = "input_" + tc.idx + ".in";
        sudoCp(tc.inPath, boxDir.resolve(inName));

        Path metaFile = metaDir.resolve("interactive_" + tc.idx + ".meta");
        int timeLimitMs = req.effectiveTimeLimitMs(); // 题面时限 × 宽容系数（抗抖动）
        int wallLimitMs = timeLimitMs * 2 + 3000; // 多进程握手，墙钟略放宽
        int memLimitKb = req.getMemoryLimitKb();

        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.addAll(lang.extraDirArgs());
        cmd.add("--env=PATH=" + RUN_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=" + secondsFromMs(timeLimitMs));
        cmd.add("--wall-time=" + secondsFromMs(wallLimitMs));
        cmd.add("--mem=" + Math.max(lang.runMemoryKb(memLimitKb), memLimitKb + req.getInteractiveMemMarginKb()));
        cmd.add("--cg-mem=" + (memLimitKb + req.getInteractiveMemMarginKb()));
        cmd.add("--processes=" + (lang.runProcesses() + req.getInteractiveProcessesExtra()));
        cmd.add("--stdout=interactive.out");
        cmd.add("--stderr=interactive.err");
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.add("./runner");
        cmd.add("./interactor");
        cmd.add(inName);
        cmd.addAll(runCmd);
        exec(cmd);

        MetaResult meta = MetaResult.parse(sudoCat(metaFile));
        String note = truncate(stripRunnerLines(readBoxFile(boxDir, "interactive.err")), req.getCheckerMsgMax());
        int t = meta.getTimeMs();
        int m = meta.getCgMemKb();

        if (meta.isCgOomKilled()) {
            return new CaseResult(tc.idx, JudgeStatus.MLE, t, m,
                    note.isBlank() ? "内存超限" : note);
        }
        if ("TO".equals(meta.getStatus())) {
            return new CaseResult(tc.idx, JudgeStatus.TLE, t, m,
                    note.isBlank() ? "运行超时" : note);
        }
        if ("XX".equals(meta.getStatus())) {
            return new CaseResult(tc.idx, JudgeStatus.SE, t, m, "交互 isolate 内部错误: " + meta.getMessage());
        }
        if ("SG".equals(meta.getStatus())) {
            return new CaseResult(tc.idx, JudgeStatus.SE, t, m,
                    "交互运行器被信号杀死 (signal " + meta.getExitSig() + "): " + note);
        }
        JudgeStatus st = InteractiveJudge.mapRunnerExitCode(meta.getExitCode());
        String msg = note.isBlank() ? InteractiveJudge.defaultMessage(st) : note;
        return new CaseResult(tc.idx, st, t, m, msg);
    }

    /** 交互题测试点发现：只认 {@code N.in}（无 {@code N.out}），按序号升序。 */
    private List<TestCase> discoverInteractiveCases(Path dataDir) throws IOException {
        if (dataDir == null || !Files.isDirectory(dataDir)) {
            return List.of();
        }
        List<TestCase> cases = new ArrayList<>();
        try (var stream = Files.list(dataDir)) {
            for (Path p : stream.toList()) {
                Matcher m = CASE_IN_PATTERN.matcher(p.getFileName().toString());
                if (!m.matches()) {
                    continue;
                }
                cases.add(new TestCase(Integer.parseInt(m.group(1)), p, null, ""));
            }
        }
        cases.sort(Comparator.comparingInt(t -> t.idx));
        return cases;
    }

    // ------------------------------------------------------------------
    // 函数式交互题（grader）
    // ------------------------------------------------------------------

    /**
     * 函数式交互题判题：选手代码 + grader.cpp + 头文件一起编译链接，逐测试点运行，输出用 checker 比对。
     *
     * <p>箱位（每槽位 4 箱，与普通题错开用途）：
     * <ul>
     *   <li>{@code boxId*4+0} 选手编译箱（仅编译型语言）——此处复用为「构建箱」：grader + 头文件 + 选手代码同箱编译</li>
     *   <li>{@code boxId*4+1} 运行箱（编译产物 + 测试数据）</li>
     *   <li>{@code boxId*4+2} 预留（与普通题的 checker 箱对齐，grader 暂不用）</li>
     * </ul>
     *
     * <p>文件名约定：grader 源文件名形如 {@code xxx_grader.cpp}，从中提取「词干」{@code xxx}，
     * 运行时把测试点输入改名为 {@code <stem>.in}，输出从 {@code <stem>.out} 读取
     * （匹配 APIO/NOI 等赛事 grader 的硬编码文件名约定）。若 grader 文件名不含
     * {@code _grader} 后缀，则词干取文件名去掉 {@code .cpp}。</p>
     *
     * <p>仅支持 C++ 语言（grader 本身为 C++）。</p>
     */
    private JudgeResult judgeGrader(JudgeRequest req, int boxId) {
        Path metaDir = null;
        int buildBox = boxId * 4;
        int runBox = boxId * 4 + 1;
        boolean buildInited = false;
        boolean runInited = false;
        try {
            // 只支持 C++（grader 是 C++）
            Language lang = validate(req);
            if (!(lang instanceof CppLanguage)) {
                return seResult("函数式交互题仅支持 C++ 语言，当前语言: " + req.getLanguage());
            }

            Path graderSrc = req.getGraderPath();
            if (graderSrc == null || !Files.isRegularFile(graderSrc)) {
                return seResult("grader 源码不存在: " + graderSrc);
            }

            metaDir = Files.createTempDirectory("ojtime-grader-");
            Path buildBoxDir = Path.of(BOX_ROOT, String.valueOf(buildBox), "box");
            Path runBoxDir = Path.of(BOX_ROOT, String.valueOf(runBox), "box");

            // 1. 初始化构建箱，写入：选手代码 + grader + 所有头文件
            init(buildBox);
            buildInited = true;

            // 选手代码（命名为 solution.cpp，避免与 grader 的 main 冲突
            // 注意：选手代码不含 main，grader 含 main，两者互补）
            writeSourceFile(req.getSourceCode(), metaDir, buildBoxDir, "solution.cpp");

            // grader 源码
            String graderFileName = graderSrc.getFileName().toString();
            sudoCp(graderSrc, buildBoxDir.resolve(graderFileName));

            // 所有头文件（从 graderHeaderDir 拷贝全部 .h / .hpp）
            Path headerDir = req.getGraderHeaderDir();
            List<Path> headerFiles = listHeaderFiles(headerDir);
            for (Path hf : headerFiles) {
                sudoCp(hf, buildBoxDir.resolve(hf.getFileName().toString()));
            }

            // 2. 先验证 grader 自身能编译通过（仅编译不链接，g++ -c）——失败 = SE（题目配置错误）
            //    原理：grader #include 了头文件，头文件有函数声明，所以 -c 编译阶段能通过；
            //    链接阶段才需要选手的函数实现。
            MetaResult gmeta = compileGraderOnly(buildBox, metaDir.resolve("grader-compile.meta"),
                    graderFileName);
            if ("XX".equals(gmeta.getStatus())) {
                return seResult("grader 编译阶段 isolate 内部错误: " + gmeta.getMessage());
            }
            if (!(gmeta.getStatus().isEmpty() && gmeta.getExitCode() == 0)) {
                String err = readBoxFile(buildBoxDir, "compile.err");
                return seResult("grader 编译失败（题目配置错误）: " + err);
            }

            // 3. 完整编译：选手代码 + grader 一起链接成可执行文件
            //    失败 = CE（选手代码问题）
            String binName = "grader_bin";
            MetaResult cmeta = compileMultiCpp(buildBox, metaDir.resolve("build.meta"),
                    List.of("solution.cpp", graderFileName), binName, req.compileOptions());
            if ("XX".equals(cmeta.getStatus())) {
                return seResult("编译阶段 isolate 内部错误: " + cmeta.getMessage());
            }
            if (!(cmeta.getStatus().isEmpty() && cmeta.getExitCode() == 0)) {
                String err = readBoxFile(buildBoxDir, "compile.err");
                return ceResult(err, cmeta);
            }

            // 4. 初始化运行箱，拷入可执行文件
            init(runBox);
            runInited = true;
            sudoCp(buildBoxDir.resolve(binName), runBoxDir.resolve(binName));

            // 5. 发现测试点（与普通题一致：N.in + N.out / N.ans 配对）
            List<TestCase> cases = discoverCases(req.getDataDir());
            if (cases.isEmpty()) {
                return seResult("测试数据目录没有找到任何 N.in / N.out 测试点: " + req.getDataDir());
            }

            // 6. 逐测试点运行
            String stem = deriveGraderStem(graderFileName);
            int[] caseScores = resolveCaseScores(req, cases.size());
            List<CaseResult> results = new ArrayList<>(cases.size());
            for (TestCase tc : cases) {
                results.add(runGraderCase(runBox, runBoxDir, metaDir, req, tc, binName, stem));
            }

            // 7. 汇总（与普通题一致：按测试点给分 + 子任务分组）
            return aggregate(results, caseScores, req.getSubtasks());

        } catch (Exception e) {
            return seResult("判题异常: " + e);
        } finally {
            if (runInited) {
                cleanup(runBox);
            }
            if (buildInited) {
                cleanup(buildBox);
            }
            if (metaDir != null) {
                deleteQuietly(metaDir);
            }
        }
    }

    /**
     * 从 grader 文件名提取「词干」：用于匹配测试数据文件名（如 cake_grader.cpp → cake → cake.in / cake.out）。
     *
     * <p>规则：
     * <ol>
     *   <li>去掉 .cpp / .cc / .cxx 后缀</li>
     *   <li>若以 {@code _grader} 结尾，去掉该后缀</li>
     *   <li>剩余部分即为词干</li>
     * </ol>
     * 若剩余为空（如文件名叫 grader.cpp），回退为 "grader"。
     */
    static String deriveGraderStem(String graderFileName) {
        if (graderFileName == null || graderFileName.isEmpty()) {
            return "grader";
        }
        String name = graderFileName;
        // 去掉 .cpp / .cc / .cxx 后缀（大小写不敏感）
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
            if ("cpp".equals(ext) || "cc".equals(ext) || "cxx".equals(ext)) {
                name = name.substring(0, dot);
            }
        }
        // 去掉 _grader 后缀
        if (name.toLowerCase(Locale.ROOT).endsWith("_grader")) {
            name = name.substring(0, name.length() - "_grader".length());
        }
        if (name.isEmpty()) {
            return "grader";
        }
        return name;
    }

    /** 列出头文件目录下所有 .h / .hpp / .hxx 文件（顶层，不递归）。 */
    private List<Path> listHeaderFiles(Path headerDir) throws IOException {
        if (headerDir == null || !Files.isDirectory(headerDir)) {
            return List.of();
        }
        List<Path> result = new ArrayList<>();
        try (var stream = Files.list(headerDir)) {
            for (Path p : stream.toList()) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (name.endsWith(".h") || name.endsWith(".hpp") || name.endsWith(".hxx")) {
                    result.add(p);
                }
            }
        }
        return result;
    }

    /**
     * 仅编译 grader（g++ -c，不链接），用于验证 grader 自身语法/语义正确。
     * 编译成功说明题目配置的 grader 源码本身没问题；失败 = SE。
     */
    private MetaResult compileGraderOnly(int boxId, Path metaFile, String graderFile) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.add("--env=PATH=" + COMPILE_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=10"); cmd.add("--wall-time=20");
        cmd.add("--mem=524288"); cmd.add("--cg-mem=524288");
        cmd.add("--processes=32");
        cmd.add("--stderr=compile.err");
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.add("/usr/bin/g++");
        cmd.add("-c");   // 仅编译不链接
        cmd.add(graderFile);
        cmd.add("-o");
        cmd.add("/dev/null"); // 目标文件丢弃，只验证编译通过
        cmd.add("-O2");
        exec(cmd);
        return MetaResult.parse(sudoCat(metaFile));
    }

    /**
     * 多文件 C++ 编译链接：g++ src1.cpp src2.cpp ... -o output [-O2] [-std=xxx]。
     * 全部源文件都在 box 根目录下。
     */
    private MetaResult compileMultiCpp(int boxId, Path metaFile,
                                       List<String> sourceFiles, String outputName,
                                       CompileOptions options) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.add("--env=PATH=" + COMPILE_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=10"); cmd.add("--wall-time=20");
        cmd.add("--mem=524288"); cmd.add("--cg-mem=524288");
        cmd.add("--processes=32");
        cmd.add("--stderr=compile.err");
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.add("/usr/bin/g++");
        cmd.addAll(sourceFiles);
        cmd.add("-o");
        cmd.add(outputName);
        if (options == null || options.isOptimize()) {
            cmd.add("-O2");
        }
        // 静态链接 libstdc++，规避运行环境 ABI 不匹配（同 CppLanguage）。
        cmd.add("-static-libstdc++");
        if (options != null) {
            String std = options.normalizedStd();
            if (std != null) {
                cmd.add("-std=" + std);
            }
        }
        exec(cmd);
        return MetaResult.parse(sudoCat(metaFile));
    }

    /**
     * 动态输出文件硬上限（KB，RLIMIT_FSIZE）：按该测试点答案文件大小计算，
     * 与普通题 runCase 口径一致：fsize = max(答案字节数 × factor / 1024, fsizeFloorKb)。
     */
    private int dynamicFsizeKb(JudgeRequest req, TestCase tc) {
        long answerBytes = 0L;
        try {
            if (tc.outPath != null && Files.isRegularFile(tc.outPath)) {
                answerBytes = Files.size(tc.outPath);
            }
        } catch (IOException ignored) {
        }
        return (int) Math.max(
                Math.min((long) Integer.MAX_VALUE, answerBytes * req.getDynamicFactor() / 1024L),
                (long) req.getFsizeFloorKb());
    }

    /**
     * 运行单个 grader 测试点：把测试输入改名为 {@code <stem>.in}，运行 grader，
     * 从 {@code <stem>.out} 读取输出，与标准答案走 checker 比对。
     */
    private CaseResult runGraderCase(int boxId, Path boxDir, Path metaDir, JudgeRequest req,
                                     TestCase tc, String binName, String stem) throws IOException {
        // 输入文件：复制为 <stem>.in（grader 按 APIO/NOI 约定读固定文件名）
        String inName = stem + ".in";
        String outName = stem + ".out";
        sudoCp(tc.inPath, boxDir.resolve(inName));

        // 清理旧输出（如果有残留）
        try {
            exec(List.of(SUDO, "-n", "rm", "-f", boxDir.resolve(outName).toString()));
        } catch (Exception ignored) {}

        Path metaFile = metaDir.resolve("grader_" + tc.idx + ".meta");
        int timeLimitMs = req.effectiveTimeLimitMs(); // 题面时限 × 宽容系数（抗抖动）
        int wallLimitMs = timeLimitMs * 2 + 1000;

        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.add("--env=PATH=" + RUN_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=" + secondsFromMs(timeLimitMs));
        cmd.add("--wall-time=" + secondsFromMs(wallLimitMs));
        cmd.add("--mem=524288");
        cmd.add("--cg-mem=" + req.getMemoryLimitKb());
        cmd.add("--processes=10");
        // 动态输出上限：与学生普通题一致，按该测试点答案文件大小计算
        cmd.add("--fsize=" + dynamicFsizeKb(req, tc));
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.add("./" + binName);
        // 不传 argv（grader 读固定文件名）；若 grader 支持 argv[1] 也可自行改造
        exec(cmd);

        MetaResult meta = MetaResult.parse(sudoCat(metaFile));

        // 学生程序自身的硬错误（TLE/MLE/RE/SE）优先判定
        CaseResult hardErr = mapStudentHardError(meta, tc.idx, timeLimitMs, req.getMemoryLimitKb(), req.getTimeLimitMs());
        if (hardErr != null) {
            return hardErr;
        }

        // 读取 grader 输出文件（<stem>.out）
        String actual = readBoxFile(boxDir, outName);

        // 用 checker 比对（默认 diff，与普通题一致）
        boolean ok = checker.compare(tc.expectedOutput, actual);
        if (ok) {
            return new CaseResult(tc.idx, JudgeStatus.AC, meta.getTimeMs(), meta.getCgMemKb(), null);
        }
        String diff = checker.describeDiff(tc.expectedOutput, actual);
        if (diff == null || diff.isBlank()) {
            diff = "输出与标准答案不一致";
        }
        return new CaseResult(tc.idx, JudgeStatus.WA, meta.getTimeMs(), meta.getCgMemKb(), diff);
    }

    // ------------------------------------------------------------------
    // 函数式交互 + 外部评分器（scorer）
    // ------------------------------------------------------------------

    /**
     * 函数式交互 + 外部评分器（scorer）判题：选手代码 + grader 编译链接，逐点运行，
     * 外部 scorer 读 in/out/ans 计算得分（支持部分分）。
     *
     * <p>箱位（每槽位 4 箱，与普通题错开用途）：
     * <ul>
     *   <li>{@code boxId*4+0} 构建箱：grader + 选手代码 + scorer 编译</li>
     *   <li>{@code boxId*4+1} 运行箱：编译产物 + 测试数据（选手运行 + scorer 运行同箱顺序执行）</li>
     * </ul>
     *
     * <p>scorer 约定：C++ 源码，命令行 {@code ./scorer input output answer}，
     * 把得分写入 {@code /tmp/_eval.score}（第一行 msg，第二行 score×10，如 "10.000000" 表满分 1.0）。
     *
     * <p>仅支持 C++ 语言（grader 本身为 C++）。</p>
     */
    private JudgeResult judgeScorer(JudgeRequest req, int boxId) {
        Path metaDir = null;
        int buildBox = boxId * 4;
        int runBox = boxId * 4 + 1;
        boolean buildInited = false;
        boolean runInited = false;
        try {
            // 只支持 C++（grader 是 C++）
            Language lang = validate(req);
            if (!(lang instanceof CppLanguage)) {
                return seResult("scorer 题仅支持 C++ 语言，当前语言: " + req.getLanguage());
            }

            Path graderSrc = req.getGraderPath();
            if (graderSrc == null || !Files.isRegularFile(graderSrc)) {
                return seResult("grader 源码不存在: " + graderSrc);
            }
            Path scorerSrc = req.getScorerPath();
            if (scorerSrc == null || !Files.isRegularFile(scorerSrc)) {
                return seResult("scorer 源码不存在: " + scorerSrc);
            }

            metaDir = Files.createTempDirectory("ojtime-scorer-");
            Path buildBoxDir = Path.of(BOX_ROOT, String.valueOf(buildBox), "box");
            Path runBoxDir = Path.of(BOX_ROOT, String.valueOf(runBox), "box");

            // 1. 初始化构建箱，写入：选手代码 + grader + 头文件 + scorer
            init(buildBox);
            buildInited = true;

            // 选手代码
            writeSourceFile(req.getSourceCode(), metaDir, buildBoxDir, "solution.cpp");

            // grader 源码
            String graderFileName = graderSrc.getFileName().toString();
            sudoCp(graderSrc, buildBoxDir.resolve(graderFileName));

            // 头文件
            Path headerDir = req.getGraderHeaderDir();
            List<Path> headerFiles = listHeaderFiles(headerDir);
            for (Path hf : headerFiles) {
                sudoCp(hf, buildBoxDir.resolve(hf.getFileName().toString()));
            }

            // scorer 源码
            String scorerFileName = scorerSrc.getFileName().toString();
            sudoCp(scorerSrc, buildBoxDir.resolve("scorer.cpp"));

            // 2. 验证 grader 自身能编译通过（g++ -c）——失败 = SE
            MetaResult gmeta = compileGraderOnly(buildBox, metaDir.resolve("grader-compile.meta"),
                    graderFileName);
            if ("XX".equals(gmeta.getStatus())) {
                return seResult("grader 编译阶段 isolate 内部错误: " + gmeta.getMessage());
            }
            if (!(gmeta.getStatus().isEmpty() && gmeta.getExitCode() == 0)) {
                String err = readBoxFile(buildBoxDir, "compile.err");
                return seResult("grader 编译失败（题目配置错误）: " + err);
            }

            // 3. 完整编译：选手代码 + grader 链接 → 可执行
            String binName = "grader_bin";
            MetaResult cmeta = compileMultiCpp(buildBox, metaDir.resolve("build.meta"),
                    List.of("solution.cpp", graderFileName), binName, req.compileOptions());
            if ("XX".equals(cmeta.getStatus())) {
                return seResult("编译阶段 isolate 内部错误: " + cmeta.getMessage());
            }
            if (!(cmeta.getStatus().isEmpty() && cmeta.getExitCode() == 0)) {
                String err = readBoxFile(buildBoxDir, "compile.err");
                return ceResult(err, cmeta);
            }

            // 4. 编译 scorer → scorer 可执行（失败 SE，题目配置错误）
            MetaResult smeta = compile(CPP, buildBox, metaDir.resolve("scorer-compile.meta"),
                    "scorer.cpp", "scorer");
            if ("XX".equals(smeta.getStatus())) {
                return seResult("scorer 编译阶段 isolate 内部错误: " + smeta.getMessage());
            }
            if (!(smeta.getStatus().isEmpty() && smeta.getExitCode() == 0)) {
                String err = readBoxFile(buildBoxDir, "compile.err");
                return seResult("scorer 编译失败（题目配置错误）: " + err);
            }

            // 5. 初始化运行箱，拷入可执行文件
            init(runBox);
            runInited = true;
            sudoCp(buildBoxDir.resolve(binName), runBoxDir.resolve(binName));
            sudoCp(buildBoxDir.resolve("scorer"), runBoxDir.resolve("scorer"));

            // 6. 发现测试点（与普通题一致：N.in + N.out/N.ans 配对）
            List<TestCase> cases = discoverCases(req.getDataDir());
            if (cases.isEmpty()) {
                return seResult("测试数据目录没有找到任何 N.in / N.out 测试点: " + req.getDataDir());
            }

            // 7. 逐测试点运行 + scorer 打分
            String stem = deriveGraderStem(graderFileName);
            int[] caseScores = resolveCaseScores(req, cases.size());
            List<CaseResult> results = new ArrayList<>(cases.size());
            for (int i = 0; i < cases.size(); i++) {
                TestCase tc = cases.get(i);
                int fullScore = (i < caseScores.length) ? caseScores[i] : 0;
                results.add(runScorerCase(runBox, runBoxDir, metaDir, req, tc,
                        binName, stem, fullScore));
            }

            // 8. 汇总（scorer 专用：部分分，状态按得分映射）
            return aggregateScorer(results, caseScores, req.getSubtasks());

        } catch (Exception e) {
            return seResult("判题异常: " + e);
        } finally {
            if (runInited) {
                cleanup(runBox);
            }
            if (buildInited) {
                cleanup(buildBox);
            }
            if (metaDir != null) {
                deleteQuietly(metaDir);
            }
        }
    }

    /**
     * 运行单个 scorer 测试点：把测试输入改名为 {@code <stem>.in}，运行 solution 产出输出，
     * 再运行 scorer 读 in/out/ans 打分，从 /tmp/_eval.score 读取得分。
     *
     * @param fullScore 该测试点满分（用于计算实际得分 = 得分比例 × 满分）
     */
    private CaseResult runScorerCase(int boxId, Path boxDir, Path metaDir, JudgeRequest req,
                                     TestCase tc, String binName, String stem, int fullScore)
            throws IOException {
        // 输入文件：复制为 <stem>.in（grader 读固定文件名）
        String inName = stem + ".in";
        String outName = stem + ".out";
        sudoCp(tc.inPath, boxDir.resolve(inName));

        // 清理旧输出
        try {
            exec(List.of(SUDO, "-n", "rm", "-f", boxDir.resolve(outName).toString()));
        } catch (Exception ignored) {}
        // 清理旧的 _eval.score
        try {
            exec(List.of(SUDO, "-n", "rm", "-f", boxDir.resolve("tmp/_eval.score").toString()));
        } catch (Exception ignored) {}

        // ---- 运行选手程序 ----
        Path metaFile = metaDir.resolve("scorer_sol_" + tc.idx + ".meta");
        int timeLimitMs = req.effectiveTimeLimitMs(); // 题面时限 × 宽容系数（抗抖动）
        int wallLimitMs = timeLimitMs * 2 + 1000;

        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.add("--env=PATH=" + RUN_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=" + secondsFromMs(timeLimitMs));
        cmd.add("--wall-time=" + secondsFromMs(wallLimitMs));
        cmd.add("--mem=524288");
        cmd.add("--cg-mem=" + req.getMemoryLimitKb());
        cmd.add("--processes=10");
        // 动态输出上限：与学生普通题一致，按该测试点答案文件大小计算
        cmd.add("--fsize=" + dynamicFsizeKb(req, tc));
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.add("./" + binName);
        exec(cmd);

        MetaResult meta = MetaResult.parse(sudoCat(metaFile));

        // 学生程序硬错误（TLE/MLE/RE/SE）优先判定，scorer 不跑了
        CaseResult hardErr = mapStudentHardError(meta, tc.idx, timeLimitMs, req.getMemoryLimitKb(), req.getTimeLimitMs());
        if (hardErr != null) {
            hardErr.setMaxScore(fullScore);
            hardErr.setScore(0);
            return hardErr;
        }

        // ---- 运行 scorer ----
        // 把答案文件也放进运行箱
        String ansName = "answer_" + tc.idx + ".ans";
        writeStringToBox(tc.expectedOutput, metaDir, "scorer_ans_" + tc.idx + ".txt",
                boxDir.resolve(ansName));

        Path scorerMeta = metaDir.resolve("scorer_run_" + tc.idx + ".meta");
        List<String> scorerCmd = List.of(
                SUDO, "-n", ISOLATE, "-b", String.valueOf(boxId), "--cg",
                "--env=PATH=" + CHECKER_ENV_PATH,
                "--run",
                "--time=" + req.getCheckerTimeS(),
                "--wall-time=" + req.getCheckerWallS(),
                "--mem=" + (req.getCheckerMemKb() * 2),
                "--cg-mem=" + req.getCheckerMemKb(),
                "--processes=" + req.getCheckerProcesses(),
                "--meta=" + scorerMeta,
                "--", "./scorer", inName, outName, ansName);
        exec(scorerCmd);

        MetaResult smeta = MetaResult.parse(sudoCat(scorerMeta));

        // scorer 自身出问题 → SE（题目配置错误）
        if (smeta.isCgOomKilled() || "TO".equals(smeta.getStatus())
                || "XX".equals(smeta.getStatus()) || "SG".equals(smeta.getStatus())
                || smeta.getExitCode() != 0) {
            String reason;
            if (smeta.isCgOomKilled()) reason = "scorer 内存超限";
            else if ("TO".equals(smeta.getStatus())) reason = "scorer 运行超时";
            else if ("XX".equals(smeta.getStatus())) reason = "scorer isolate 内部错误: " + smeta.getMessage();
            else if ("SG".equals(smeta.getStatus())) reason = "scorer 崩溃 (signal " + smeta.getExitSig() + ")";
            else reason = "scorer 异常退出 (exit=" + smeta.getExitCode() + ")";
            CaseResult r = new CaseResult(tc.idx, JudgeStatus.SE, meta.getTimeMs(), meta.getCgMemKb(), reason);
            r.setMaxScore(fullScore);
            r.setScore(0);
            return r;
        }

        // ---- 读取 /tmp/_eval.score ----
        // isolate 沙箱内 /tmp 映射到主机侧 BOX_ROOT/<boxId>/tmp/tmp/（不在 box/ 内）
        Path scorePath = Path.of(BOX_ROOT, String.valueOf(boxId), "tmp", "tmp", "_eval.score");
        String scoreText = "";
        try {
            scoreText = sudoCat(scorePath);
        } catch (Exception e) {
            // 文件不存在 → 下面判 SE
        }
        if (scoreText == null || scoreText.isBlank()) {
            CaseResult r = new CaseResult(tc.idx, JudgeStatus.SE, meta.getTimeMs(), meta.getCgMemKb(),
                    "scorer 未产出 /tmp/_eval.score");
            r.setMaxScore(fullScore);
            r.setScore(0);
            return r;
        }

        // 解析：第一行 msg，第二行 score×10
        String[] lines = scoreText.split("\\n");
        if (lines.length < 2) {
            CaseResult r = new CaseResult(tc.idx, JudgeStatus.SE, meta.getTimeMs(), meta.getCgMemKb(),
                    "/tmp/_eval.score 格式异常（行数不足）: " + truncate(scoreText, 200));
            r.setMaxScore(fullScore);
            r.setScore(0);
            return r;
        }

        String msg = lines[0].trim();
        double scoreTimes10;
        try {
            scoreTimes10 = Double.parseDouble(lines[1].trim());
        } catch (NumberFormatException e) {
            CaseResult r = new CaseResult(tc.idx, JudgeStatus.SE, meta.getTimeMs(), meta.getCgMemKb(),
                    "/tmp/_eval.score 第二行不是数字: " + truncate(lines[1], 200));
            r.setMaxScore(fullScore);
            r.setScore(0);
            return r;
        }

        // scoreTimes10 范围 0~10（对应 0~1.0 的比例分）
        double ratio = Math.max(0.0, Math.min(1.0, scoreTimes10 / 10.0));
        int earned = (int) Math.round(ratio * fullScore);
        // 边界：比例接近满分但因四舍五入可能略低，确保满分情况正确
        if (ratio >= 0.9999 && earned < fullScore) earned = fullScore;
        if (ratio <= 0.0001 && earned > 0) earned = 0;

        // 状态映射：满分 → AC，0 分 → WA，中间 → 部分分（用 AC 状态但分数不满，或用 WA？）
        // 采用：满分 = AC，其余 = WA（但 score 字段反映实际得分）——前端展示以得分为准
        JudgeStatus status = (earned >= fullScore) ? JudgeStatus.AC : JudgeStatus.WA;
        String displayMsg = msg.isBlank()
                ? (status == JudgeStatus.AC ? null : "部分分：" + earned + "/" + fullScore)
                : msg;

        CaseResult r = new CaseResult(tc.idx, status, meta.getTimeMs(), meta.getCgMemKb(), displayMsg);
        r.setMaxScore(fullScore);
        r.setScore(earned);
        return r;
    }

    /**
     * scorer 汇总：逐点得分已在 runScorerCase 中计算好（score 字段），直接累加。
     * 状态仍取最坏；支持子任务分组计分。
     */
    private JudgeResult aggregateScorer(List<CaseResult> cases, int[] caseScores,
                                         List<SubtaskConfig> subtasks) {
        JudgeStatus worst = JudgeStatus.AC;
        int maxTime = 0;
        int maxMem = 0;
        int totalScore = 0;
        int totalMax = 0;
        for (int i = 0; i < cases.size(); i++) {
            CaseResult c = cases.get(i);
            int full = (caseScores != null && i < caseScores.length) ? caseScores[i] : 0;
            // score 已由 runScorerCase 设定，但确保 maxScore 正确
            if (c.getMaxScore() == 0) c.setMaxScore(full);
            totalScore += c.getScore();
            totalMax += c.getMaxScore();
            maxTime = Math.max(maxTime, c.getTimeMs());
            maxMem = Math.max(maxMem, c.getMemoryKb());
            if (severity(c.getStatus()) > severity(worst)) {
                worst = c.getStatus();
            }
        }
        if (subtasks != null && !subtasks.isEmpty()) {
            // 子任务模式：按子任务配置汇总
            Map<Integer, Integer> earnedByCase = new HashMap<>();
            for (CaseResult c : cases) {
                earnedByCase.put(c.getCaseIdx(), c.getScore());
            }
            Map<Integer, String> caseSubtask = new HashMap<>();
            for (SubtaskConfig s : subtasks) {
                if (s.getId() == null) continue;
                for (Integer ci : s.caseIndices()) {
                    caseSubtask.putIfAbsent(ci, s.getId());
                }
            }
            for (CaseResult c : cases) {
                c.setSubtaskId(caseSubtask.get(c.getCaseIdx()));
            }
            List<SubtaskScorer.SubtaskScore> subtaskScores =
                    SubtaskScorer.compute(subtasks, earnedByCase);
            int score = 0;
            int max = 0;
            for (SubtaskScorer.SubtaskScore s : subtaskScores) {
                score += s.getScore();
                max += s.getMaxScore();
            }
            JudgeResult result = new JudgeResult(worst, score, maxTime, maxMem, null, cases);
            result.setMaxScore(max);
            result.setSubtaskResults(subtaskScores);
            return result;
        }
        JudgeResult result = new JudgeResult(worst, totalScore, maxTime, maxMem, null, cases);
        result.setMaxScore(totalMax);
        return result;
    }

    // ------------------------------------------------------------------
    // 步骤实现
    // ------------------------------------------------------------------

    /** 校验请求并解析语言实现（不支持的语言在此抛异常，异常信息含支持列表）。 */
    private Language validate(JudgeRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("JudgeRequest 不能为空");
        }
        if (req.getSourceCode() == null || req.getSourceCode().isBlank()) {
            throw new IllegalArgumentException("sourceCode 不能为空");
        }
        return Languages.of(req.getLanguage());
    }

    private void init(int boxId) throws IOException {
        ExecResult r = exec(List.of(SUDO, "-n", ISOLATE, "--cg", "--init", "-b", String.valueOf(boxId)));
        if (r.exitCode != 0) {
            throw new IOException("isolate --init 失败 (box " + boxId + "): " + r.stderr);
        }
    }

    private void cleanup(int boxId) {
        try {
            exec(List.of(SUDO, "-n", ISOLATE, "--cg", "--cleanup", "-b", String.valueOf(boxId)));
        } catch (Exception ignored) {
            // 清理失败不能掩盖判题结果，仅记录性忽略
        }
    }

    /** 把源码先落到 metaDir 临时文件，再 sudo cp 进 box（避开 tee 回显）。 */
    private void writeSourceFile(String content, Path metaDir, Path boxDir, String fileName) throws IOException {
        Path tmp = metaDir.resolve(fileName);
        Files.writeString(tmp, content, StandardCharsets.UTF_8);
        sudoCp(tmp, boxDir.resolve(fileName));
    }

    /** 把一段字符串写入 box 内文件（先落 metaDir 临时文件，再 sudo cp）。 */
    private void writeStringToBox(String content, Path metaDir, String tmpName, Path boxFile) throws IOException {
        Path tmp = metaDir.resolve(tmpName);
        Files.writeString(tmp, content == null ? "" : content, StandardCharsets.UTF_8);
        sudoCp(tmp, boxFile);
    }

    /** 在 box 内按语言编译一个源文件（仅编译型语言调用），不传编译选项（语言默认）。 */
    private MetaResult compile(Language lang, int boxId, Path metaFile, String srcName, String outName) throws IOException {
        return compile(lang, boxId, metaFile, srcName, outName, null);
    }

    /**
     * 在 box 内按语言编译一个源文件（仅编译型语言调用）。
     *
     * @param options 编译选项（可选）；仅 C++ 会据此追加 {@code -std} / {@code -O2}
     */
    private MetaResult compile(Language lang, int boxId, Path metaFile, String srcName, String outName,
                               CompileOptions options) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.addAll(lang.extraDirArgs());
        cmd.add("--env=PATH=" + COMPILE_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=10"); cmd.add("--wall-time=20"); cmd.add("--mem=" + lang.compileMemoryKb()); cmd.add("--cg-mem=524288");
        cmd.add("--processes=32");
        cmd.add("--stderr=compile.err");
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.addAll(lang.compileCommand(srcName, outName, options));
        exec(cmd);
        // 注意：isolate 退出码 1 表示沙箱内程序失败（如编译报错），属正常流程；
        // 结果以 meta 文件为准，这里不抛异常。
        return MetaResult.parse(sudoCat(metaFile));
    }

    /**
     * 编译验证 checker 源码（SPJ 上传时预检用）。
     *
     * @param sourceCode checker 源码完整文本
     * @return null 表示编译通过，否则返回编译错误信息
     */
    public String verifyCheckerCompile(String sourceCode) {
        int verifyBox = CHECKER_VERIFY_BOX + 4 * slotOffset;
        Path metaDir = null;
        boolean inited = false;
        try {
            metaDir = Files.createTempDirectory("ojtime-check-");
            Path boxDir = Path.of(BOX_ROOT, String.valueOf(verifyBox), "box");
            init(verifyBox);
            inited = true;
            writeSourceFile(sourceCode, metaDir, boxDir, "checker.cpp");
            // testlib 风格 checker：连 vendored testlib.h 一起拷入再编译
            if (isTestlibChecker(sourceCode)) {
                String tl = testlibSource();
                if (tl == null) {
                    return "内置 testlib.h 缺失，无法编译 testlib 风格 checker";
                }
                writeSourceFile(tl, metaDir, boxDir, "testlib.h");
            }
            MetaResult m = compile(CPP, verifyBox, metaDir.resolve("checker-compile.meta"),
                    "checker.cpp", "checker");
            if (m.getStatus().isEmpty() && m.getExitCode() == 0) {
                return null;
            }
            String err = readBoxFile(boxDir, "compile.err");
            if (err == null || err.isBlank()) {
                err = "checker 编译失败: status=" + m.getStatus()
                        + " exitcode=" + m.getExitCode() + " " + m.getMessage();
            }
            return err;
        } catch (Exception e) {
            return "checker 编译验证异常: " + e.getMessage();
        } finally {
            if (inited) {
                cleanup(verifyBox);
            }
            if (metaDir != null) {
                deleteQuietly(metaDir);
            }
        }
    }

    private CaseResult runSpareCase(int boxId, Path parentMetaDir, Path compileDir,
                                    JudgeRequest req, TestCase testCase, List<String> runCmd,
                                    Language lang) throws IOException {
        Path metaDir = Files.createTempDirectory(parentMetaDir, "spare-");
        Path runDir = Path.of(BOX_ROOT, String.valueOf(boxId), "box");
        try {
            init(boxId);
            populateRunBox(runDir, metaDir, compileDir, lang, req);
            return runCaseWithRetry(boxId, runDir, -1, null, metaDir, req, testCase, false, false, runCmd,
                    lang, () -> resetRunBox(boxId, runDir, metaDir, compileDir, lang, req));
        } finally {
            cleanup(boxId);
            deleteQuietly(metaDir);
        }
    }

    private void resetRunBox(int boxId, Path runDir, Path metaDir, Path compileDir,
                             Language lang, JudgeRequest req) {
        try {
            cleanup(boxId);
            init(boxId);
            populateRunBox(runDir, metaDir, compileDir, lang, req);
        } catch (IOException e) {
            throw new UncheckedIOException("重建运行箱失败", e);
        }
    }

    private void populateRunBox(Path runDir, Path metaDir, Path compileDir,
                                Language lang, JudgeRequest req) throws IOException {
        if (compileDir == null) {
            writeSourceFile(req.getSourceCode(), metaDir, runDir, lang.sourceFileName());
            return;
        }
        String suffix = lang.compileProductSuffix();
        if (suffix == null || suffix.isEmpty()) {
            String product = lang.compileProductName();
            sudoCp(compileDir.resolve(product), runDir.resolve(product));
            return;
        }
        for (String name : listBoxFilesBySuffix(compileDir, suffix)) {
            sudoCp(compileDir.resolve(name), runDir.resolve(name));
        }
    }

    /** 单点重试耗尽时保留首次超限结果，其他测试点继续正常判题。 */
    private CaseResult runCaseWithRetry(int boxId, Path boxDir, int checkerBoxId, Path checkerBoxDir,
                                        Path metaDir, JudgeRequest req, TestCase tc, boolean spj, boolean testlib,
                                        List<String> runCmd, Language lang, Runnable reinitRunBox) throws IOException {
        CaseResult first = null;
        for (int attempt = 1; ; attempt++) {
            long startNanos = System.nanoTime();
            if (attempt > 1) {
                // 重建运行箱，清除上一次运行的 cgroup 内存统计和 OOM 标记。
                reinitRunBox.run();
            }
            CaseResult result = runCase(boxId, boxDir, checkerBoxId, checkerBoxDir, metaDir, req, tc, spj, testlib, runCmd, lang);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            JudgeStatus status = result.getStatus();
            boolean retry = shouldRetryCase(status, result.getTimeMs(), req.effectiveTimeLimitMs(),
                    attempt, req.getRetryCount());
            LOG.log(System.Logger.Level.INFO,
                    "判题测试点 record={0} case={1} attempt={2} status={3} cpuMs={4} elapsedMs={5} retry={6}",
                    String.valueOf(req.getRecordId()), tc.idx, attempt, status, String.valueOf(result.getTimeMs()),
                    String.valueOf(elapsedMs), retry);

            if (status != JudgeStatus.TLE && status != JudgeStatus.MLE) {
                return result;
            }
            if (!retry) {
                return first == null ? result : first;
            }
            if (first == null) {
                first = result;
            }
        }
    }

    static boolean shouldRetryCase(JudgeStatus status, int cpuMs, int cpuLimitMs, int attempt, int retryCount) {
        if (attempt > retryCount) {
            return false;
        }
        if (status == JudgeStatus.TLE) {
            // CPU 已耗尽配额时直接采用结果。CPU 低于配额的墙钟超时最多复跑一次。
            return attempt == 1 && cpuMs < cpuLimitMs;
        }
        return status == JudgeStatus.MLE;
    }

    /** 运行单个测试点：先跑学生程序，再做 diff 比对或 SPJ checker 判定。 */
    private CaseResult runCase(int boxId, Path boxDir, int checkerBoxId, Path checkerBoxDir,
                               Path metaDir, JudgeRequest req, TestCase tc, boolean spj, boolean testlib,
                               List<String> runCmd, Language lang) throws IOException {
        // 比赛模式：输入输出文件名为 <pid>.in / <pid>.out（匹配 freopen）
        // 普通模式：输入输出文件名为 input_N.in / output_N.out（走 isolate --stdin/--stdout 管道）
        boolean contestMode = req.getContestModePid() != null && !req.getContestModePid().isBlank();
        String inName;
        String outName;
        if (contestMode) {
            inName = req.getContestModePid() + ".in";
            outName = req.getContestModePid() + ".out";
        } else {
            inName = "input_" + tc.idx + ".in";
            outName = "output_" + tc.idx + ".out";
        }
        sudoCp(tc.inPath, boxDir.resolve(inName));

        Path metaFile = metaDir.resolve("case_" + tc.idx + ".meta");
        int timeLimitMs = req.effectiveTimeLimitMs(); // 题面时限 × 宽容系数（抗抖动）
        int wallLimitMs = timeLimitMs * 2 + 1000; // 时限*2+1 秒

        List<String> cmd = new ArrayList<>();
        cmd.add(SUDO); cmd.add("-n"); cmd.add(ISOLATE);
        cmd.add("-b"); cmd.add(String.valueOf(boxId)); cmd.add("--cg");
        cmd.addAll(lang.extraDirArgs());
        cmd.add("--env=PATH=" + RUN_ENV_PATH);
        cmd.add("--run");
        cmd.add("--time=" + secondsFromMs(timeLimitMs));
        cmd.add("--wall-time=" + secondsFromMs(wallLimitMs));
        cmd.add("--mem=" + lang.runMemoryKb(req.getMemoryLimitKb()));
        cmd.add("--cg-mem=" + req.getMemoryLimitKb());
        cmd.add("--processes=" + lang.runProcesses());
        // 动态输出上限：按该测试点答案文件大小计算（防无限输出 + 不误伤大输出题）
        //   readLimit = max(答案字节数 × factor, minReadLimitBytes)
        //   fsizeKb   = max(答案字节数 × factor / 1024, fsizeFloorKb)
        long answerBytes = 0L;
        try {
            if (tc.outPath != null && Files.isRegularFile(tc.outPath)) {
                answerBytes = Files.size(tc.outPath);
            }
        } catch (IOException ignored) {
        }
        int dynamicReadLimit = Math.max(
                (int) Math.min((long) Integer.MAX_VALUE, answerBytes * req.getDynamicFactor()),
                req.getMinReadLimitBytes());
        int dynamicFsizeKb = (int) Math.max(
                Math.min((long) Integer.MAX_VALUE, answerBytes * req.getDynamicFactor() / 1024L),
                (long) req.getFsizeFloorKb());

        // 输出文件硬保护：无限输出/死循环刷屏时由内核 SIGXFSZ 杀死，防止撑爆磁盘与判题堆
        cmd.add("--fsize=" + dynamicFsizeKb);
        // 比赛模式：代码自己 freopen 读写文件，不用 isolate 管道传输入输出。
        // 但必须把 stdin 接到 /dev/null——否则没写 freopen 的程序会在 cin 上阻塞等待输入，
        // 白白挂满 --wall-time（现象：CPU 只耗 1~2ms 却因墙钟超时报 TLE）。
        // 接 /dev/null 后，未 freopen 的程序会立即读到 EOF，快速得出 WA/RE 结果。
        if (contestMode) {
            cmd.add("--stdin=/dev/null");
        } else {
            cmd.add("--stdin=" + inName);
            cmd.add("--stdout=" + outName);
        }
        cmd.add("--meta=" + metaFile);
        cmd.add("--");
        cmd.addAll(runCmd);
        exec(cmd);
        // isolate 退出码 1 表示沙箱内程序失败（TLE/RE/MLE 等），结果以 meta 为准。
        MetaResult meta = MetaResult.parse(sudoCat(metaFile));

        // 学生程序自身的硬错误（TLE/MLE/RE/SE）与 checker 无关，优先判定
        CaseResult hardErr = mapStudentHardError(meta, tc.idx, timeLimitMs, req.getMemoryLimitKb(), req.getTimeLimitMs());
        if (hardErr != null) {
            return hardErr;
        }

        // 学生程序正常结束（exit 0），再决定 AC/WA
        if (spj) {
            BoundedRead outRead = sudoCatBounded(boxDir.resolve(outName), dynamicReadLimit);
            return runChecker(checkerBoxId, checkerBoxDir, metaDir, tc, outRead.text,
                    meta.getTimeMs(), meta.getCgMemKb(), testlib, req);
        }
        // 普通题：流式比对（大答案/大输出也不爆堆；口径与 DiffChecker trim 模式一致）
        boolean ok;
        String diff;
        if (tc.outPath != null && Files.isRegularFile(tc.outPath)) {
            Path studTmp = metaDir.resolve("actual_" + tc.idx + ".txt");
            try {
                sudoCp(boxDir.resolve(outName), studTmp);
                ok = StreamDiffChecker.equalFiles(tc.outPath, studTmp);
                diff = ok ? null : StreamDiffChecker.describeFiles(tc.outPath, studTmp);
            } finally {
                deleteQuietly(studTmp);
            }
        } else {
            // 退路：无答案文件（不应发生）→ 用预读文本比
            BoundedRead outRead = sudoCatBounded(boxDir.resolve(outName), dynamicReadLimit);
            ok = checker.compare(tc.expectedOutput, outRead.text);
            diff = ok ? null : checker.describeDiff(tc.expectedOutput, outRead.text);
        }
        if (ok) {
            return new CaseResult(tc.idx, JudgeStatus.AC, meta.getTimeMs(), meta.getCgMemKb(), null);
        }
        if (diff == null || diff.isBlank()) {
            diff = "输出与标准答案不一致";
        }
        return new CaseResult(tc.idx, JudgeStatus.WA, meta.getTimeMs(), meta.getCgMemKb(), diff);
    }

    /**
     * 将学生程序单点运行 meta 中的<b>硬错误</b>映射为判题状态；正常结束（exit 0）返回 null。
     *
     * <p>优先级（先命中先返回）：
     * <ol>
     *   <li>cg-oom-killed=1 → MLE（cgroup 物理内存精确超限）</li>
     *   <li>status=TO → TLE</li>
     *   <li>status=XX → SE（isolate 自身错误）</li>
     *   <li>status=SG → RE（信号致死，如段错误）</li>
     *   <li>status=RE 或 exitcode!=0 → RE</li>
     *   <li>exitcode=0 → null（正常结束，交给 checker 判定）</li>
     * </ol></p>
     *
     * @param meta        student meta
     * @param caseIdx     测试点序号
     * @param timeLimitMs 本题时限（毫秒），用于 TLE 描述
     * @param memLimitKb  本题内存限制（KB），用于 MLE 描述
     */
    private CaseResult mapStudentHardError(MetaResult meta, int caseIdx, int timeLimitMs, int memLimitKb) {
        return mapStudentHardError(meta, caseIdx, timeLimitMs, memLimitKb, timeLimitMs);
    }

    /**
     * @param timeLimitMs        实际生效时限（含宽容系数）——判定/内部用
     * @param displayTimeLimitMs 展示给学生的时限（题面原始时限，不含宽容系数）
     */
    private CaseResult mapStudentHardError(MetaResult meta, int caseIdx, int timeLimitMs, int memLimitKb,
                                          int displayTimeLimitMs) {
        int timeMs = meta.getTimeMs();
        int memKb = meta.getCgMemKb();
        if (meta.isCgOomKilled()) {
            return new CaseResult(caseIdx, JudgeStatus.MLE, timeMs, memKb, "MemoryLimitExceeded: 内存超限");
        }
        if ("TO".equals(meta.getStatus())) {
            return new CaseResult(caseIdx, JudgeStatus.TLE, timeMs, memKb, "TimeLimitExceeded: 运行超时");
        }
        if ("XX".equals(meta.getStatus())) {
            return new CaseResult(caseIdx, JudgeStatus.SE, timeMs, memKb, "SystemError: 判题机内部错误：" + meta.getMessage());
        }
        if ("SG".equals(meta.getStatus())) {
            // RE 只报固定文案，不带具体信号原因
            return new CaseResult(caseIdx, JudgeStatus.RE, timeMs, memKb, "RuntimeError: 运行时错误");
        }
        if ("RE".equals(meta.getStatus()) || meta.getExitCode() != 0) {
            return new CaseResult(caseIdx, JudgeStatus.RE, timeMs, memKb, "RuntimeError: 运行时错误");
        }
        return null;
    }

    /** 常见终止信号的展示名（未知信号回退为 “信号 N”）。 */
    private static String signalName(int sig) {
        return switch (sig) {
            case 4 -> "非法指令";
            case 6 -> "程序异常中止";
            case 8 -> "浮点运算错误（如除零）";
            case 9 -> "被强制终止（通常为内存超限）";
            case 11 -> "访问了非法内存";
            case 24 -> "CPU 时间超限";
            case 25 -> "输出文件过大";
            default -> "被信号终止";
        };
    }

    /**
     * 在 checker 箱内运行 SPJ checker 判定单个测试点。
     *
     * <p>约定命令行 {@code ./checker input.in output.out answer.out}（与 testlib.h 一致）。
     * checker 超时/OOM/被信号杀死/isolate 内部错 → SE（checker 故障，非学生 WA）。
     * 学生程序的 time/mem 沿用其自身 meta（不含 checker）。</p>
     *
     * <p><b>退出码判定</b>：
     * <ul>
     *   <li>普通 SPJ checker：0=AC，非 0=WA（历史约定）。</li>
     *   <li>testlib.h 风格 checker（{@code testlib=true}）：按 testlib 约定解析——
     *       0(_ok)=AC、1(_wa)=WA、2(_pe)=PE、3(_fail)=SE、4(_dirt)=WA，
     *       5(_points)/≥16(_partially)=WA（当前不支持按 checker 部分给分）。</li>
     * </ul></p>
     */
    private CaseResult runChecker(int checkerBoxId, Path checkerBoxDir, Path metaDir, TestCase tc,
                                  String actual, int studentTimeMs, int studentMemKb, boolean testlib,
                                  JudgeRequest req)
            throws IOException {
        // 把输入、学生输出、标准答案铺进 checker 箱
        sudoCp(tc.inPath, checkerBoxDir.resolve("input.in"));
        writeStringToBox(actual, metaDir, "spj_actual_" + tc.idx + ".txt", checkerBoxDir.resolve("output.out"));
        writeStringToBox(tc.expectedOutput, metaDir, "spj_ans_" + tc.idx + ".txt", checkerBoxDir.resolve("answer.out"));

        Path checkerMeta = metaDir.resolve("checker_" + tc.idx + ".meta");
        List<String> cmd = List.of(
                SUDO, "-n", ISOLATE, "-b", String.valueOf(checkerBoxId), "--cg",
                "--env=PATH=" + CHECKER_ENV_PATH,
                "--run",
                "--time=" + req.getCheckerTimeS(),
                "--wall-time=" + req.getCheckerWallS(),
                "--mem=" + (req.getCheckerMemKb() * 2),
                "--cg-mem=" + req.getCheckerMemKb(),
                "--processes=" + req.getCheckerProcesses(),
                "--stdout=checker.out",
                "--stderr=checker.err",
                "--meta=" + checkerMeta,
                "--", "./checker", "input.in", "output.out", "answer.out");
        exec(cmd);
        MetaResult meta = MetaResult.parse(sudoCat(checkerMeta));
        String verdict = truncate(joinMsg(readBoxFile(checkerBoxDir, "checker.out"),
                readBoxFile(checkerBoxDir, "checker.err")), req.getCheckerMsgMax());

        // checker 超时/崩溃/OOM/内部错 → SE（题目配置错误，非学生 WA）
        if (meta.isCgOomKilled()) {
            return new CaseResult(tc.idx, JudgeStatus.SE, studentTimeMs, studentMemKb,
                    "checker 内存超限 (cg-oom-killed)");
        }
        if ("TO".equals(meta.getStatus())) {
            return new CaseResult(tc.idx, JudgeStatus.SE, studentTimeMs, studentMemKb, "checker 超时");
        }
        if ("XX".equals(meta.getStatus())) {
            return new CaseResult(tc.idx, JudgeStatus.SE, studentTimeMs, studentMemKb,
                    "checker isolate 内部错误: " + meta.getMessage());
        }
        if ("SG".equals(meta.getStatus())) {
            return new CaseResult(tc.idx, JudgeStatus.SE, studentTimeMs, studentMemKb,
                    "checker 崩溃 (signal " + meta.getExitSig() + "): " + verdict);
        }
        int exit = meta.getExitCode();
        if (!testlib) {
            // 普通 SPJ checker：exit 0 = AC；非 0 = WA（checker 给出「错误答案」判定）
            if (exit == 0) {
                return new CaseResult(tc.idx, JudgeStatus.AC, studentTimeMs, studentMemKb,
                        verdict.isBlank() ? null : verdict);
            }
            String base = "特判程序（checker）判定为错误答案";
            return new CaseResult(tc.idx, JudgeStatus.WA, studentTimeMs, studentMemKb,
                    verdict.isBlank()
                            ? base + "（checker 无输出，exit=" + exit + "）"
                            : base + "：" + verdict);
        }
        // testlib.h 风格 checker：按 testlib 退出码语义映射
        JudgeStatus status;
        String label;
        if (exit == TESTLIB_OK) {
            status = JudgeStatus.AC;
            label = null;
        } else if (exit == TESTLIB_WA) {
            status = JudgeStatus.WA;
            label = "答案错误（testlib _wa）";
        } else if (exit == TESTLIB_PE) {
            status = JudgeStatus.PE;
            label = "格式错误（Presentation Error，testlib _pe）";
        } else if (exit == TESTLIB_FAIL) {
            // checker 自身失败（_fail）→ 题目配置/checker 问题，非学生问题
            return new CaseResult(tc.idx, JudgeStatus.SE, studentTimeMs, studentMemKb,
                    "checker 判定失败（testlib _fail）" + (verdict.isBlank() ? "" : "：" + verdict));
        } else if (exit == TESTLIB_DIRT) {
            status = JudgeStatus.WA;
            label = "输出含多余内容或格式不合法（testlib _dirt）";
        } else if (exit == TESTLIB_POINTS) {
            status = JudgeStatus.WA;
            label = "checker 返回部分分（testlib _points 未携带百分比）";
        } else if (exit >= TESTLIB_PARTIALLY_BASE) {
            int percent = exit - TESTLIB_PARTIALLY_BASE;
            if (percent > 100) {
                status = JudgeStatus.SE;
                label = "checker 部分分百分比超出 100";
            } else {
                CaseResult partial = new CaseResult(tc.idx, JudgeStatus.WA, studentTimeMs, studentMemKb,
                        verdict.isBlank() ? "部分通过 " + percent + "%" : verdict);
                partial.setCheckerScorePercent(percent);
                return partial;
            }
        } else {
            status = JudgeStatus.WA;
            label = "未识别的 checker 退出码（exit=" + exit + "）";
        }
        // AC 无「错误原因」label，直接存 checker 的通过说明（无则 null）
        String msg;
        if (label == null) {
            msg = verdict.isBlank() ? null : verdict;
        } else if (!verdict.isBlank()) {
            msg = label + "：" + verdict;
        } else {
            msg = label + "（checker 无输出）";
        }
        return new CaseResult(tc.idx, status, studentTimeMs, studentMemKb, msg);
    }

    /**
     * 判断 checker 源码是否为 testlib.h 风格（含 {@code #include "testlib.h"} / {@code <testlib.h>}）。
     */
    static boolean isTestlibChecker(String source) {
        if (source == null || source.isEmpty()) {
            return false;
        }
        return TESTLIB_INCLUDE_PATTERN.matcher(source).find();
    }

    /** testlib include 检测正则（容忍空白与双引号/尖括号）。 */
    private static final Pattern TESTLIB_INCLUDE_PATTERN =
            Pattern.compile("#\\s*include\\s*[\"<]testlib\\.h[\">]");

    /** 读取内置 vendored testlib.h 源码（首次读入缓存）；资源缺失返回 null。 */
    static String testlibSource() {
        String cached = testlibSourceCache;
        if (cached != null) {
            return cached;
        }
        try (InputStream in = IsolateSandbox.class.getResourceAsStream(TESTLIB_RESOURCE)) {
            if (in == null) {
                return null;
            }
            String s = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            testlibSourceCache = s;
            return s;
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 汇总
    // ------------------------------------------------------------------

    /**
     * 整题汇总：状态仍按「全 AC 才 AC，否则取最坏」；得分按测试点给分——
     * 每个 AC 的测试点得该点满分，其余状态得 0。
     *
     * <p><b>子任务（阶段66）</b>：当 {@code subtasks} 非空时，整题得分改为 Σ 各已计分子任务得分
     * （见 {@link SubtaskScorer}），整题满分改为 Σ 各子任务满分；逐点明细仍保留各点自身得分/满分。
     * {@code subtasks} 为 null / 空时行为与阶段62 <b>完全一致</b>。</p>
     *
     * <p>严重度排序（越大越坏）：AC &lt; WA &lt; TLE &lt; MLE &lt; RE &lt; SE。
     * CE 在编译阶段已提前返回，不进入此方法。</p>
     *
     * @param cases      逐点结果（顺序须与 {@code caseScores} 对应）
     * @param caseScores 各测试点满分（由 {@link #resolveCaseScores} 得出）
     * @param subtasks   子任务配置（可空；空则回退阶段62 默认规则）
     */
    static JudgeResult aggregate(List<CaseResult> cases, int[] caseScores, List<SubtaskConfig> subtasks) {
        JudgeStatus worst = JudgeStatus.AC;
        int maxTime = 0;
        int maxMem = 0;
        int totalScore = 0;
        int totalMax = 0;
        for (int i = 0; i < cases.size(); i++) {
            CaseResult c = cases.get(i);
            int full = (caseScores != null && i < caseScores.length) ? caseScores[i] : 0;
            int earned = c.getStatus() == JudgeStatus.AC ? full
                    : c.getCheckerScorePercent() == null ? 0 : full * c.getCheckerScorePercent() / 100;
            c.setMaxScore(full);
            c.setScore(earned);
            totalScore += earned;
            totalMax += full;
            maxTime = Math.max(maxTime, c.getTimeMs());
            maxMem = Math.max(maxMem, c.getMemoryKb());
            if (severity(c.getStatus()) > severity(worst)) {
                worst = c.getStatus();
            }
        }
        if (subtasks != null && !subtasks.isEmpty()) {
            // 子任务模式：题目得分 = Σ 各已计分子任务得分，满分 = Σ 各子任务满分
            Map<Integer, Integer> earnedByCase = new HashMap<>();
            for (CaseResult c : cases) {
                earnedByCase.put(c.getCaseIdx(), c.getScore());
            }
            // 回填每个测试点所属子任务 id（用于结果页分组展示）
            Map<Integer, String> caseSubtask = new HashMap<>();
            for (SubtaskConfig s : subtasks) {
                if (s.getId() == null) {
                    continue;
                }
                for (Integer ci : s.caseIndices()) {
                    caseSubtask.putIfAbsent(ci, s.getId());
                }
            }
            for (CaseResult c : cases) {
                c.setSubtaskId(caseSubtask.get(c.getCaseIdx()));
            }
            List<SubtaskScorer.SubtaskScore> subtaskScores = SubtaskScorer.compute(subtasks, earnedByCase);
            int score = 0;
            int max = 0;
            for (SubtaskScorer.SubtaskScore s : subtaskScores) {
                score += s.getScore();
                max += s.getMaxScore();
            }
            JudgeResult result = new JudgeResult(worst, score, maxTime, maxMem, null, cases);
            result.setMaxScore(max);
            result.setSubtaskResults(subtaskScores);
            return result;
        }
        JudgeResult result = new JudgeResult(worst, totalScore, maxTime, maxMem, null, cases);
        result.setMaxScore(totalMax);
        return result;
    }

    /**
     * 解析本题各测试点的满分：显式设置的每点分数优先（长度须等于测试点个数），
     * 否则按题目总分平均分配（余数给后点）。
     */
    private static int[] resolveCaseScores(JudgeRequest req, int caseCount) {
        List<Integer> explicit = req == null ? null : req.getCaseScores();
        int total = req == null ? 100 : req.getTotalScore();
        return CaseScoreAllocator.resolve(explicit, total, caseCount);
    }

    /** 状态严重度数值，用于取“最坏”。 */
    private static int severity(JudgeStatus s) {
        return switch (s) {
            case AC -> 0;
            case WA -> 1;
            case PE -> 2;
            case TLE -> 3;
            case MLE -> 4;
            case RE -> 5;
            case SE -> 6;
            default -> 7; // CE 等不应出现在逐点结果中
        };
    }

    private JudgeResult ceResult(String compilerErr, MetaResult meta) {
        String msg = (compilerErr == null || compilerErr.isBlank()) ? "编译失败（编译器无输出）" : compilerErr;
        // CE 无学生程序运行，内存峰值无意义（不能把 g++ 编译内存上报为程序内存），故置 0
        return new JudgeResult(JudgeStatus.CE, 0, meta.getTimeMs(), 0, msg, new ArrayList<>());
    }

    private JudgeResult seResult(String msg) {
        return new JudgeResult(JudgeStatus.SE, 0, 0, 0, msg, new ArrayList<>());
    }

    // ------------------------------------------------------------------
    // 测试数据发现
    // ------------------------------------------------------------------

    private static final class TestCase {
        final int idx;
        final Path inPath;
        final Path outPath;
        final String expectedOutput;

        TestCase(int idx, Path inPath, Path outPath, String expectedOutput) {
            this.idx = idx;
            this.inPath = inPath;
            this.outPath = outPath;
            this.expectedOutput = expectedOutput;
        }
    }

    private List<TestCase> discoverCases(Path dataDir) throws IOException {
        if (dataDir == null || !Files.isDirectory(dataDir)) {
            return List.of();
        }
        List<TestCase> cases = new ArrayList<>();
        try (var stream = Files.list(dataDir)) {
            for (Path p : stream.toList()) {
                Matcher m = CASE_IN_PATTERN.matcher(p.getFileName().toString());
                if (!m.matches()) {
                    continue;
                }
                int idx = Integer.parseInt(m.group(1));
                // 标准答案：优先 N.out，缺失时回退 N.ans（两种后缀均支持）
                Path outPath = dataDir.resolve(idx + ".out");
                if (!Files.isRegularFile(outPath)) {
                    outPath = dataDir.resolve(idx + ".ans");
                }
                if (!Files.isRegularFile(outPath)) {
                    continue;
                }
                // 标准答案：小文件预读进内存（供 SPJ/评分器等使用）；大文件不读（走流式比对，避免爆堆）。
                long ansSize = Files.size(outPath);
                String expected = ansSize <= ANS_PRELOAD_MAX_BYTES
                        ? Files.readString(outPath, StandardCharsets.UTF_8)
                        : null;
                cases.add(new TestCase(idx, p, outPath, expected));
            }
        }
        cases.sort(Comparator.comparingInt(t -> t.idx));
        return cases;
    }

    // ------------------------------------------------------------------
    // 底层命令 / 文件辅助
    // ------------------------------------------------------------------

    private static final class ExecResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        ExecResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    /** exec 子进程输出读取上限（字节）：防无限输出撑爆堆。默认 8MB，可配置。 */
    public int getExecOutputLimitBytes() {
        return execOutputLimitBytes;
    }

    public void setExecOutputLimitBytes(int bytes) {
        this.execOutputLimitBytes = Math.max(65536, bytes);
    }

    private ExecResult exec(List<String> cmd) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Process p = pb.start();
        // 并发读 stdout/stderr（避免 pipe 缓冲区满导致子进程阻塞/死锁），各自限制上限防爆堆。
        var outFuture = readBoundedAsync(p.getInputStream(), execOutputLimitBytes);
        var errFuture = readBoundedAsync(p.getErrorStream(), execOutputLimitBytes);
        int code;
        try {
            code = p.waitFor();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
            throw new IOException("等待子进程被中断", e);
        }
        String out;
        String err;
        try {
            out = outFuture.get();
            err = errFuture.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            p.destroyForcibly();
            throw new IOException("读取子进程输出被中断", e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IOException("读取子进程输出失败", e.getCause());
        }
        return new ExecResult(code, out, err);
    }

    /** 异步读取流，最多读 {@code limit} 字节；超出部分丢弃（防无限输出爆堆）。 */
    private static java.util.concurrent.Future<String> readBoundedAsync(java.io.InputStream in, int limit) {
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try (in) {
                java.io.ByteArrayOutputStream buf = new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int total = 0;
                int n;
                while ((n = in.read(chunk)) != -1) {
                    if (total >= limit) {
                        continue; // 超限后继续读完并丢弃（保证子进程不被阻塞），但不再累积
                    }
                    int w = Math.min(n, limit - total);
                    buf.write(chunk, 0, w);
                    total += w;
                }
                String s = new String(buf.toByteArray(), StandardCharsets.UTF_8);
                if (total >= limit) {
                    s = s + "\n[truncated: output exceeded " + limit + " bytes]";
                }
                return s;
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    private String sudoCat(Path path) throws IOException {
        ExecResult r = exec(List.of(SUDO, "-n", CAT, path.toString()));
        if (r.exitCode != 0) {
            throw new IOException("sudo cat 失败 (" + path + "): " + r.stderr);
        }
        return r.stdout;
    }

    private void sudoCp(Path src, Path dst) throws IOException {
        ExecResult r = exec(List.of(SUDO, "-n", CP, src.toString(), dst.toString()));
        if (r.exitCode != 0) {
            throw new IOException("sudo cp 失败 (" + src + " -> " + dst + "): " + r.stderr);
        }
    }

    /** 列出 box 顶层目录中指定后缀的普通文件名（用于 Java 拷全部 .class 产物）。 */
    private List<String> listBoxFilesBySuffix(Path boxDir, String suffix) throws IOException {
        ExecResult r = exec(List.of(SUDO, "-n", FIND, boxDir.toString(),
                "-maxdepth", "1", "-type", "f", "-name", "*" + suffix));
        if (r.exitCode != 0) {
            throw new IOException("sudo find 失败 (" + boxDir + "): " + r.stderr);
        }
        List<String> names = new ArrayList<>();
        for (String line : r.stdout.split("\n")) {
            String name = line.trim();
            if (!name.isEmpty()) {
                names.add(Path.of(name).getFileName().toString());
            }
        }
        return names;
    }

    private String readBoxFile(Path boxDir, String name) {
        try {
            return sudoCat(boxDir.resolve(name));
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 去掉运行器自身的调试摘要行（以 {@code runner:} 开头），只保留交互器/选手的
     * stderr 作为该测试点的可读信息，避免向学生暴露判题机内部细节。
     */
    private static String stripRunnerLines(String s) {
        if (s == null || s.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (String line : s.split("\n")) {
            if (line.startsWith("runner:")) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString().trim();
    }

    private static String joinMsg(String stdout, String stderr) {
        String s = stdout == null ? "" : stdout.trim();
        String e = stderr == null ? "" : stderr.trim();
        if (s.isEmpty()) {
            return e;
        }
        if (e.isEmpty()) {
            return s;
        }
        return s + "\n" + e;
    }

    private static String truncate(String s, int max) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private static String secondsFromMs(int ms) {
        if (ms % 1000 == 0) {
            return String.valueOf(ms / 1000);
        }
        return String.format(Locale.ROOT, "%.3f", ms / 1000.0);
    }

    // ------------------------------------------------------------------
    // 自测运行辅助（阶段59）
    // ------------------------------------------------------------------

    /** 校验自测请求并解析语言实现（不支持的语言在 Languages.of 抛异常）。 */
    private Language validateRun(RunRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("RunRequest 不能为空");
        }
        if (req.getSourceCode() == null || req.getSourceCode().isBlank()) {
            throw new IllegalArgumentException("sourceCode 不能为空");
        }
        return Languages.of(req.getLanguage());
    }

    private RunResult runSe(String msg) {
        return new RunResult(RunStatus.SE, "", "", 0, 0, msg, false);
    }

    /**
     * 把自测单次运行 meta 映射为 {@link RunStatus}。
     * 优先级同正式判题的单点硬错误映射：cg-oom→MLE、TO→TLE、XX→SE、SG/非零退出→RE，否则 OK。
     */
    private RunStatus mapRunStatus(MetaResult meta) {
        if (meta.isCgOomKilled()) {
            return RunStatus.MLE;
        }
        if ("TO".equals(meta.getStatus())) {
            return RunStatus.TLE;
        }
        if ("XX".equals(meta.getStatus())) {
            return RunStatus.SE;
        }
        if ("SG".equals(meta.getStatus())) {
            return RunStatus.RE;
        }
        if ("RE".equals(meta.getStatus()) || meta.getExitCode() != 0) {
            return RunStatus.RE;
        }
        return RunStatus.OK;
    }

    /** 有界读取结果：解码后的文本 + 是否被截断。 */
    private static final class BoundedRead {
        final String text;
        final boolean truncated;

        BoundedRead(String text, boolean truncated) {
            this.text = text;
            this.truncated = truncated;
        }
    }

    /**
     * 用 {@code sudo cat} 读取 box 内文件，最多读取 {@code maxBytes} 字节。
     *
     * <p>多读 1 字节用于判断是否被截断；读满即关闭管道（可能触发 cat 的 SIGPIPE），
     * 并强制结束子进程，保证不会把海量输出拉进内存。文件不存在/读取失败返回空文本。</p>
     */
    private BoundedRead sudoCatBounded(Path path, int maxBytes) {
        int limit = Math.max(1, maxBytes);
        Process p = null;
        try {
            p = new ProcessBuilder(List.of(SUDO, "-n", CAT, path.toString())).start();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            boolean truncated = false;
            try (InputStream in = p.getInputStream()) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    int room = limit + 1 - bos.size();
                    if (room <= 0) {
                        truncated = true;
                        break;
                    }
                    if (n > room) {
                        bos.write(buf, 0, room);
                        truncated = true;
                        break;
                    }
                    bos.write(buf, 0, n);
                }
            }
            byte[] raw = bos.toByteArray();
            boolean cut = truncated || raw.length > limit;
            int len = Math.min(raw.length, limit);
            return new BoundedRead(new String(raw, 0, len, StandardCharsets.UTF_8), cut);
        } catch (Exception e) {
            return new BoundedRead("", false);
        } finally {
            if (p != null) {
                p.destroyForcibly();
            }
        }
    }

    private static void deleteQuietly(Path dir) {
        try (var stream = Files.walk(dir)) {
            for (Path p : stream.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
        }
    }
}
