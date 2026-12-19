package com.ojtime.web.judge;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.judge.JudgeService;
import com.ojtime.judge.answer.AnswerJudge;
import com.ojtime.judge.model.CaseResult;
import com.ojtime.judge.model.JudgeRequest;
import com.ojtime.judge.model.JudgeResult;
import com.ojtime.judge.objective.ObjectiveJudge;
import com.ojtime.judge.score.SubtaskScorer;
import com.ojtime.web.badge.BadgeService;
import com.ojtime.web.coin.CoinService;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.entity.ProblemData;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.judge.sandbox.TestCaseFiles;
import com.ojtime.web.problem.mapper.ProblemDataMapper;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.SubtaskSupport;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.RecordCase;
import com.ojtime.web.record.dto.SubtaskResultVO;
import com.ojtime.web.record.mapper.RecordCaseMapper;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.support.AnswerFiles;
import com.ojtime.web.setting.SystemSettingService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.ojtime.web.contestmode.service.ContestModeSubmitService;
import com.ojtime.web.plan.service.PlanJudgeService;

/**
 * 内置判题调度器：应用启动后起一个后台线程，轮询 record 表中的 WAITING 任务，
 * 调用 judge-core 判题并回写结果。
 *
 * <p>并发固定 1（2 核小机器，护住内存），每轮间隔可配置。judge-core 内部已用
 * try/finally 保证 isolate box cleanup，本层只需保证调度线程自身永不中断，
 * 任何单条任务异常都被捕获并回写 SE，不向上抛出。</p>
 */
@Component
public class JudgeDispatcher {

    private static final Logger log = LoggerFactory.getLogger(JudgeDispatcher.class);

    private final RecordMapper recordMapper;
    private final RecordCaseMapper recordCaseMapper;
    private final ProblemMapper problemMapper;
    private final ProblemDataMapper problemDataMapper;
    private final JudgeService judgeService;
    private final ObjectiveSupport objectiveSupport;
    private final StorageProperties storage;
    private final CoinService coinService;
    private final BadgeService badgeService;
    private final SystemSettingService settingService;
    private final PlanJudgeService planJudgeService;
    private final com.ojtime.web.specialty.SpecialtyTrainingService specialtyTrainingService;

    /** 轮询间隔毫秒（默认值；运行时每轮从系统设置动态读取，见 {@link #pollIntervalMs()}） */
    @Value("${ojtime.judge.poll-interval-ms:2000}")
    private long pollIntervalMsCfg;

    /**
     * 判题超时阈值（毫秒）：JUDGING 持续超过该时长即视为卡死，回收到 WAITING。
     *
     * <p><b>必须远大于</b>最长正常判题时间，避免误伤正在判的记录。默认 <b>10 分钟</b>
     * （单条判题通常秒级到几十秒）。运行时每轮从系统设置动态读取，见
     * {@link #judgingTimeoutMs()}；键为 {@code judge.judgingTimeoutMs}。</p>
     */
    @Value("${ojtime.judge.judging-timeout-ms:600000}")
    private long judgingTimeoutMsCfg;

    /**
     * 超时回收检查周期（毫秒）。扫描开销极小，默认 60s 一次，避免每轮轮询都查库。
     * 运行时每轮动态读取，见 {@link #timeoutCheckIntervalMs()}。
     */
    @Value("${ojtime.judge.timeout-check-interval-ms:60000}")
    private long timeoutCheckIntervalMsCfg;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread dispatcherThread;
    /** 固定大小 worker 线程池：线程数 = 并发数，每个 worker 线程永久绑定一个 boxId。 */
    private ExecutorService workerPool;
    private final SynchronousQueue<Runnable> spareCases = new SynchronousQueue<>(true);

    /** 调度并发数（每轮动态读取，改完下一轮生效） */
    private int concurrency() {
        return settingService.getJudgeSchedulerConcurrency(2);
    }

    public JudgeDispatcher(RecordMapper recordMapper,
                           RecordCaseMapper recordCaseMapper,
                           ProblemMapper problemMapper,
                           ProblemDataMapper problemDataMapper,
                           JudgeService judgeService,
                           ObjectiveSupport objectiveSupport,
                           StorageProperties storage,
                           CoinService coinService,
                           BadgeService badgeService,
                           SystemSettingService settingService,
                           PlanJudgeService planJudgeService,
                           com.ojtime.web.specialty.SpecialtyTrainingService specialtyTrainingService) {
        this.recordMapper = recordMapper;
        this.recordCaseMapper = recordCaseMapper;
        this.problemMapper = problemMapper;
        this.problemDataMapper = problemDataMapper;
        this.judgeService = judgeService;
        this.objectiveSupport = objectiveSupport;
        this.storage = storage;
        this.coinService = coinService;
        this.badgeService = badgeService;
        this.settingService = settingService;
        this.planJudgeService = planJudgeService;
        this.specialtyTrainingService = specialtyTrainingService;
    }

    // ------------------------------------------------------------------
    // 171 评测机参数：运行时动态读取（改完下一轮即热生效），无值/非法回退 @Value 默认
    // ------------------------------------------------------------------

    /** 本轮轮询间隔（毫秒），从系统设置动态读取（judge.scheduler.pollIntervalMs）。 */
    @Autowired
    private TransactionTemplate transactions;

    private boolean publish(Record record, Runnable write) {
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            if (recordMapper.lockAttempt(record.getId(), record.getJudgeAttempt()) == null) {
                return false;
            }
            recordCaseMapper.deleteByRecordId(record.getId());
            recordMapper.updateSubtaskResults(record.getId(), null);
            recordMapper.setDataVersion(record.getId(), record.getDataVersion());
            write.run();
            return true;
        }));
    }

    private long pollIntervalMs() {
        long v = settingService.getJudgeSchedulerPollIntervalMs(pollIntervalMsCfg);
        return v > 0 ? v : pollIntervalMsCfg;
    }

    /** 本轮判题超时阈值（毫秒），从系统设置动态读取。 */
    private long judgingTimeoutMs() {
        return settingService.getJudgeJudgingTimeoutMs(judgingTimeoutMsCfg);
    }

    /** 本轮超时回收检查周期（毫秒），从系统设置动态读取。 */
    private long timeoutCheckIntervalMs() {
        return settingService.getJudgeTimeoutCheckIntervalMs(timeoutCheckIntervalMsCfg);
    }

    @PostConstruct
    public void start() {
        int conc = Math.max(1, concurrency());
        recoverInterruptedJobs();
        workerPool = buildPool(conc);
        running.set(true);
        // 启动 N 个 worker：每个 worker 线程永久占用一个 boxId（= 其索引），循环捞任务判题
        for (int i = 0; i < conc; i++) {
            final int boxId = i;
            workerPool.submit(() -> workerLoop(boxId));
        }
        // 调度线程：只负责周期超时回收（捞任务由各 worker 自己做）
        dispatcherThread = new Thread(this::maintenanceLoop, "judge-dispatcher");
        dispatcherThread.setDaemon(true);
        dispatcherThread.start();
        log.info("判题调度器已启动，轮询间隔 {}ms，并发 {}（worker 各自独立 boxId）",
                pollIntervalMs(), conc);
    }

    /** 构建固定大小线程池（线程名 judge-worker-N）。 */
    private ExecutorService buildPool(int conc) {
        return Executors.newFixedThreadPool(conc, r -> {
            Thread t = new Thread(r, "judge-worker");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    public void stop() {
        running.set(false);
        if (dispatcherThread != null) {
            dispatcherThread.interrupt();
        }
        if (workerPool != null) {
            workerPool.shutdownNow();
            try {
                workerPool.awaitTermination(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        log.info("判题调度器已停止");
    }

    /**
     * worker 主循环：每个线程永久绑定一个 boxId，循环「原子捞任务 → 判题 → 回写」。
     *
     * <p>由于 boxId 与线程一一对应，<b>任何时刻绝不会有两条判题共用同一 boxId</b>，
     * 从根本上一劳永逸地避免了沙箱资源竞争（隔离编译箱/运行箱互不干扰）。</p>
     */
    private void workerLoop(int boxId) {
        while (running.get()) {
            Record record = null;
            try {
                record = claimNext();
            } catch (Throwable e) {
                log.error("worker {} 捞任务异常", boxId, e);
                sleepQuietly(pollIntervalMs());
                continue;
            }
            if (record == null) {
                runSpareCaseOrWait();
                continue;
            }
            try {
                judgeOneWithBox(record, boxId);
            } catch (Throwable e) {
                log.error("判题失败 record={} worker={}", record.getId(), boxId, e);
                try {
                    markSystemError(record, "系统错误: " + e);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void runSpareCaseOrWait() {
        try {
            Runnable testCase = spareCases.poll(pollIntervalMs(), TimeUnit.MILLISECONDS);
            if (testCase != null) {
                testCase.run();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean tryScheduleSpareCase(Runnable testCase) {
        return running.get() && recordMapper.selectOneWaiting() == null && spareCases.offer(testCase);
    }

    /** 维护线程：周期做「运行期超时回收」（与启动自愈互补）。 */
    private void maintenanceLoop() {
        long lastTimeoutCheck = 0L;
        while (running.get()) {
            try {
                long now = System.currentTimeMillis();
                if (now - lastTimeoutCheck >= timeoutCheckIntervalMs()) {
                    lastTimeoutCheck = now;
                    recycleTimedOutJobs();
                }
            } catch (Throwable e) {
                log.error("维护循环异常", e);
            }
            sleepQuietly(Math.max(1000L, Math.min(pollIntervalMs(), 5000L)));
        }
    }

    /**
     * 启动自愈：应用启动时（判题线程开始轮询前）执行一次，把上次服务在判题中途重启
     * 残留的 JUDGING 记录恢复为 WAITING，交由本调度器重新判，避免永久卡 JUDGING。
     *
     * <p>顺序：先清逐点明细、再重置状态（与既有重测逻辑一致），谓词同为
     * {@code status = 'JUDGING'}，幂等可复跑。本方法是启动一次性动作，<b>不</b>放进轮询循环；
     * 任何异常都被吞掉并记日志，绝不影响后续轮询。</p>
     */
    private void recoverInterruptedJobs() {
        try {
            int recovered = recordMapper.recoverJudgingToWaiting();
            log.info("判题调度器启动：恢复 {} 条中断的判题任务（JUDGING → WAITING）", recovered);
        } catch (Exception e) {
            log.error("判题调度器启动自愈失败（不影响后续轮询）", e);
        }
    }

    /**
     * 运行期超时回收：把抢单时刻早于「现在 - 阈值」的 JUDGING 记录重置为 WAITING，
     * 交由本调度器重判。
     *
     * <p>解决判题线程运行中假死/OOM（进程未退出、线程卡住）导致记录永久卡 JUDGING——
     * 启动自愈只在服务重启时兜底，覆盖不到这种情况，两者互补。</p>
     *
     * <p>顺序与既有重测/自愈逻辑一致：<b>先清逐点明细、再重置状态</b>，谓词一致，幂等可复跑。
     * 阈值取 {@link #judgingTimeoutMs}（默认 10 分钟，远大于最长正常判题时间）。任何异常
     * 都被吞掉并记日志，绝不影响轮询线程。</p>
     */
    private void recycleTimedOutJobs() {
        try {
            long timeoutSeconds = Math.max(1L, judgingTimeoutMs() / 1000L);
            int recycled = recordMapper.recycleTimedOutJudging(timeoutSeconds);
            if (recycled > 0) {
                log.warn("判题超时回收：{} 条（JUDGING 超过 {}）", recycled, timeoutDisplay());
            }
        } catch (Exception e) {
            log.error("判题超时回收失败（不影响后续轮询）", e);
        }
    }

    /** 超时阈值的人类可读文案（整分钟显示「X 分钟」，否则「X 秒」），仅用于日志。 */
    private String timeoutDisplay() {
        long judgingTimeoutMs = judgingTimeoutMs();
        if (judgingTimeoutMs % 60000L == 0) {
            return judgingTimeoutMs / 60000L + " 分钟";
        }
        return Math.max(1L, judgingTimeoutMs / 1000L) + " 秒";
    }

    /** 原子抢占下一条 WAITING 任务（WAITING → JUDGING）。 */
    private Record claimNext() {
        Record waiting = recordMapper.selectOneWaiting();
        if (waiting == null) {
            return null;
        }
        String attempt = java.util.UUID.randomUUID().toString();
        int claimed = recordMapper.claim(waiting.getId(), attempt);
        if (claimed == 0) {
            // 已被抢占（并发时），跳过
            return null;
        }
        waiting.setJudgeAttempt(attempt);
        return waiting;
    }

    /** 判单条记录并回写（旧接口，固定 boxId=0）。 */
    private void judgeOne(Record record) throws Exception {
        judgeOneWithBox(record, 0);
    }

    /** 判单条记录，使用指定 boxId（并发时每个 worker 用独立沙箱）。 */
    private void judgeOneWithBox(Record record, int boxId) throws Exception {
        // 比赛模式「校验失败」记录（提交时未通过 zip 目录/freopen 校验）：
        // code_path = contest_mode_failed，没落盘源码文件。重测时直接保持 0 分，
        // 并写入与提交时一致的测试点明细（不读不存在的源码文件，避免 NoSuchFileException SE）。
        if ("contest_mode_failed".equals(record.getCodePath())) {
            markContestModeInvalidRejudge(record);
            log.info("比赛模式校验失败记录重测，保持 0 分 record={}", record.getId());
            return;
        }
        Problem problem = problemMapper.selectById(record.getProblemId());
        if (problem == null) {
            markSystemError(record, "系统错误: 题目不存在 id=" + record.getProblemId());
            return;
        }
        // 客观题：不走 isolate 编译运行，直接结构化判分
        if ("objective".equalsIgnoreCase(problem.getType())) {
            judgeObjective(record, problem);
            return;
        }
        // 提交答案题：不编译不运行，把答案文本当作「输出」与各 case 的 .out 逐点比对
        if ("answer".equalsIgnoreCase(problem.getType())) {
            judgeAnswer(record, problem);
            return;
        }
        ProblemData data = loadLatestData(record.getProblemId());
        record.setDataVersion(data == null ? null : data.getVersion());
        if (data == null) {
            markSystemError(record, "系统错误: 题目测试数据不存在 problemId=" + record.getProblemId());
            return;
        }

        if (ProblemDataStorageService.usesTextPairs(problem, data)) {
            String issue = data.getStoragePath() == null ? "未上传测试数据"
                    : TestCaseFiles.scan(storage.resolve(data.getStoragePath())).checkCount(data.getCaseCount());
            if (issue != null) {
                markSystemError(record, "系统错误: 测试数据不完整，请联系老师");
                return;
            }
        }

        // 比赛模式（备赛状态）提交：重测时也重新跑一遍 freopen 校验，
        // 与提交时口径一致——不通过则直接判 0 分（WA），不进编译/判题。
        // 防止学生把 freopen 注释掉后「先混过提交、再靠重测得 TLE」绕过。
        if (Boolean.TRUE.equals(record.getContestMode())) {
            String srcForCheck = readSource(record);
            ContestModeSubmitService.FreopenCheckResult fr =
                    ContestModeSubmitService.validateFreopen(srcForCheck, problem.getPid());
            if (!fr.isOk()) {
                markContestModeInvalid(record, fr.getMessage());
                log.info("比赛模式提交校验未通过，判 0 分 record={} reason={}", record.getId(), fr.getMessage());
                return;
            }
        }

        // 判定 checker 类型与 SPJ checker / 交互器路径
        String checkerType = data.getCheckerType() == null ? "diff" : data.getCheckerType();
        Path spjPath = null;
        Path interactorPath = null;
        Path graderPath = null;
        Path graderHeaderDir = null;
        Path scorerPath = null;
        if ("interactive".equalsIgnoreCase(problem.getType())) {
            // 交互题：必须已配置交互器才能判题，否则 SE（题目配置问题，非学生问题）
            if (!"interactive".equalsIgnoreCase(checkerType)
                    || data.getSpjPath() == null || data.getSpjPath().isBlank()) {
                markSystemError(record, "系统错误: 交互题未配置交互器（请教师先上传交互器）");
                return;
            }
            interactorPath = storage.resolve(data.getSpjPath());
            if (!Files.isRegularFile(interactorPath)) {
                markSystemError(record, "系统错误: 交互器文件不存在: " + data.getSpjPath());
                return;
            }
            checkerType = "interactive";
        } else if ("grader".equalsIgnoreCase(problem.getType())) {
            // 函数式交互题（grader）：必须已配置 grader 才能判题，否则 SE
            boolean isScorer = "scorer".equalsIgnoreCase(checkerType);
            if (!("grader".equalsIgnoreCase(checkerType) || isScorer)
                    || data.getSpjPath() == null || data.getSpjPath().isBlank()) {
                markSystemError(record, "系统错误: 函数式交互题未配置 grader（请教师先上传 grader 包）");
                return;
            }
            // grader 题只支持 C++（grader 本身是 C++，需要和选手代码一起编译链接）
            if (record.getLanguage() == null
                    || (!record.getLanguage().toLowerCase().startsWith("cpp")
                    && !record.getLanguage().equalsIgnoreCase("c++")
                    && !record.getLanguage().equalsIgnoreCase("cplusplus"))) {
                publish(record, () -> recordMapper.finish(record.getId(), "CE", 0, null, null,
                        "函数式交互题（grader）仅支持 C++ 语言提交。"));
                return;
            }
            graderPath = storage.resolve(data.getSpjPath());
            if (!Files.isRegularFile(graderPath)) {
                markSystemError(record, "系统错误: grader 文件不存在: " + data.getSpjPath());
                return;
            }
            // 头文件目录：grader 所在目录（同一目录下的所有 .h/.hpp 都算头文件）
            graderHeaderDir = graderPath.getParent();

            // scorer 模式：额外需要 scorer 源码
            if (isScorer) {
                if (data.getScorerPath() == null || data.getScorerPath().isBlank()) {
                    markSystemError(record, "系统错误: scorer 题未配置评分器（scorer.cpp）");
                    return;
                }
                scorerPath = storage.resolve(data.getScorerPath());
                if (!Files.isRegularFile(scorerPath)) {
                    markSystemError(record, "系统错误: scorer 文件不存在: " + data.getScorerPath());
                    return;
                }
                checkerType = "scorer";
            } else {
                checkerType = "grader";
            }
        } else {
            // 特判（SPJ）：题目类型为 spj，或该数据版本标记为 spj（含数据包内嵌 checker.cpp 自动启用）
            // 都必须已配置 checker 才能判题，否则 SE（题目配置问题，非学生问题）
            boolean spjProblem = "spj".equalsIgnoreCase(problem.getType());
            boolean spjData = "spj".equalsIgnoreCase(checkerType)
                    && data.getSpjPath() != null && !data.getSpjPath().isBlank();
            if (spjData || spjProblem) {
                if (data.getSpjPath() == null || data.getSpjPath().isBlank()) {
                    markSystemError(record,
                            "系统错误: 特判题未配置 checker（请教师先上传 checker 或含 checker.cpp 的数据包）");
                    return;
                }
                spjPath = storage.resolve(data.getSpjPath());
                if (!Files.isRegularFile(spjPath)) {
                    markSystemError(record, "系统错误: checker 文件不存在: " + data.getSpjPath());
                    return;
                }
                checkerType = "spj";
            }
        }

        String sourceCode = readSource(record);
        Path dataDir = storage.resolve(data.getStoragePath());

        JudgeRequest req = new JudgeRequest(
                record.getLanguage(),
                sourceCode,
                dataDir,
                problem.getTimeMs() == null ? settingService.getJudgeDefaultTimeMs(1000) : problem.getTimeMs(),
                problem.getMemoryKb() == null ? settingService.getJudgeDefaultMemoryKb(262144) : problem.getMemoryKb(),
                checkerType,
                spjPath,
                record.getStd(),
                record.getOptimize());
        req.setRecordId(record.getId());
        req.setInteractorPath(interactorPath);
        req.setGraderPath(graderPath);
        req.setGraderHeaderDir(graderHeaderDir);
        req.setScorerPath(scorerPath);
        // 按测试点给分：题目总分 + （可选的）显式每点分数
        req.setTotalScore(problemTotalScore(problem));
        req.setCaseScores(resolveCaseScoreOverrides(data));
        // 子任务分组（阶段66，可选）：未配置时为空 → judge-core 走阶段62 默认规则
        req.setSubtasks(SubtaskSupport.parseConfig(data.getSubtaskConfig()));

        // ---- 174 测评机配置（热加载：每次判题读取最新值）----
        req.setExecOutputLimitBytes(settingService.getJudgeOutputExecLimitBytes(JudgeRequest.DEFAULT_EXEC_OUTPUT_LIMIT_BYTES));
        req.setDynamicFactor(settingService.getJudgeOutputDynamicFactor(JudgeRequest.DEFAULT_DYNAMIC_FACTOR));
        req.setMinReadLimitBytes(settingService.getJudgeOutputMinReadLimitBytes(JudgeRequest.DEFAULT_MIN_READ_LIMIT_BYTES));
        req.setFsizeFloorKb(settingService.getJudgeOutputFsizeFloorKb(JudgeRequest.DEFAULT_FSIZE_FLOOR_KB));
        req.setCheckerTimeS(settingService.getJudgeCheckerTimeS(JudgeRequest.DEFAULT_CHECKER_TIME_S));
        req.setCheckerWallS(settingService.getJudgeCheckerWallS(JudgeRequest.DEFAULT_CHECKER_WALL_S));
        req.setCheckerMemKb(settingService.getJudgeCheckerMemKb(JudgeRequest.DEFAULT_CHECKER_MEM_KB));
        req.setCheckerProcesses(settingService.getJudgeCheckerProcesses(JudgeRequest.DEFAULT_CHECKER_PROCESSES));
        req.setCheckerMsgMax(settingService.getJudgeCheckerMsgMax(JudgeRequest.DEFAULT_CHECKER_MSG_MAX));
        req.setInteractiveMemMarginKb(settingService.getJudgeInteractiveMemMarginKb(JudgeRequest.DEFAULT_INTERACTIVE_MEM_MARGIN_KB));
        req.setInteractiveProcessesExtra(settingService.getJudgeInteractiveProcessesExtra(JudgeRequest.DEFAULT_INTERACTIVE_PROCESSES_EXTRA));
        // ---- 抗抖动：时限宽容系数 + TLE/MLE 智能重试（热生效，每次判题读最新值）----
        req.setToleranceFactor(settingService.getJudgeTimeToleranceFactor(JudgeRequest.DEFAULT_TOLERANCE_FACTOR));
        req.setTimeGracePercent(settingService.getJudgeTimeGracePercent());
        req.setRetryCount(settingService.getJudgeTimeRetryCount(JudgeRequest.DEFAULT_RETRY_COUNT));

        // 比赛模式（备赛状态）：标记后判题机将测试数据按 <pid>.in / <pid>.out 命名，匹配 freopen
        if (Boolean.TRUE.equals(record.getContestMode())) {
            req.setContestModePid(problem.getPid());
        }

        if ("diff".equalsIgnoreCase(checkerType) && settingService.isParallelCaseProblem(problem.getPid())) {
            req.setSpareWorker(this::tryScheduleSpareCase);
        }
        JudgeResult result = judgeService.judge(req, boxId);
        applyResult(record, result);
    }

    /** 回写整题结果 + 逐点明细（先清空明细保证幂等）。 */
    private void applyResult(Record record, JudgeResult result) {
        Long recordId = record.getId();
        if (!publish(record, () -> {
            recordMapper.finish(recordId,
                    result.getStatus().name(),
                    result.getScore(),
                    result.getTimeMs(),
                    result.getMemoryKb(),
                    result.getCompilerMessage());

            List<CaseResult> cases = result.getCases();
            if (cases != null) {
                for (CaseResult c : cases) {
                    RecordCase rc = new RecordCase();
                    rc.setRecordId(recordId);
                    rc.setCaseIdx(c.getCaseIdx());
                    rc.setStatus(c.getStatus().name());
                    rc.setScore(c.getScore());
                    rc.setMaxScore(c.getMaxScore());
                    rc.setTimeMs(c.getTimeMs());
                    rc.setMemoryKb(c.getMemoryKb());
                    rc.setMessage(c.getMessage());
                    rc.setSubtaskId(c.getSubtaskId());
                    recordCaseMapper.insert(rc);
                }
            }
            // 子任务得分汇总（阶段66；未配置时写 NULL）
            persistSubtaskResults(recordId, result.getSubtaskResults());
            log.info("判题完成 record={} status={} score={} time={}ms mem={}KB cases={}",
                    recordId, result.getStatus(), result.getScore(),
                    result.getTimeMs(), result.getMemoryKb(),
                    cases == null ? 0 : cases.size());
        })) return;

        // 整题 AC：发首次通过哇点（幂等，失败不影响判题主流程）
        if ("AC".equals(result.getStatus().name())) {
            awardFirstAcQuietly(record);
        }

        // 个性化学习规划状态机回调（normal + answer 终态；try/catch 包死，判题不受影响）
        planCallbackQuietly(record);
    }

    /** 判客观题：解析标准答案 JSON + 学生答案 YAML → ObjectiveJudge 判分 → 回写。 */
    private void judgeObjective(Record record, Problem problem) throws Exception {
        Map<String, ObjectiveJudge.AnswerDef> std;
        try {
            std = objectiveSupport.parseStdAnswers(problem.getObjectiveAnswers());
        } catch (IllegalArgumentException e) {
            // 标准答案配置错误 → SE（题目配置问题，非学生问题）
            markSystemError(record, "系统错误: 客观题标准答案配置错误: " + e.getMessage());
            return;
        }

        String yaml = readSource(record);
        Map<String, Object> user;
        try {
            user = objectiveSupport.parseUserAnswer(yaml);
        } catch (IllegalArgumentException e) {
            // 学生答案 YAML 非法 → WA 0（对齐 Hydro "Unable to parse answer"）
            publish(record, () -> recordMapper.finish(record.getId(), "WA", 0, 0, 0,
                    "Unable to parse answer: " + e.getMessage()));
            log.info("客观题学生答案解析失败 record={} err={}", record.getId(), e.getMessage());
            return;
        }

        ObjectiveJudge.Result result = ObjectiveJudge.judge(user, std);
        applyObjectiveResult(record, result);
    }

    /** 回写客观题结果：整题 AC/WA + 累计分 + 逐题明细（先清空保证幂等）。 */
    private void applyObjectiveResult(Record record, ObjectiveJudge.Result result) {
        Long recordId = record.getId();
        int score = (int) Math.round(result.getScore());
        if (!publish(record, () -> {
            recordMapper.finish(recordId, result.getStatus().name(), score, 0, 0, null);

            int idx = 1;
            for (ObjectiveJudge.QuestionResult q : result.getQuestions()) {
                RecordCase rc = new RecordCase();
                rc.setRecordId(recordId);
                rc.setCaseIdx(idx++);
                rc.setStatus(q.getStatus().name());
                rc.setScore((int) Math.round(q.getScore()));
                rc.setTimeMs(0);
                rc.setMemoryKb(0);
                rc.setMessage(q.getMessage() + " (题" + q.getQuestionId() + ": " + formatScore(q.getScore()) + " 分)");
                recordCaseMapper.insert(rc);
            }
            log.info("客观题判分完成 record={} status={} score={} questions={}",
                    recordId, result.getStatus(), result.getScore(), result.getQuestions().size());
        })) return;

        // 整题 AC（满分）：发首次通过哇点
        if ("AC".equals(result.getStatus().name())) {
            awardFirstAcQuietly(record);
        }

        // 个性化学习规划状态机回调（objective 终态；try/catch 包死，判题不受影响）
        planCallbackQuietly(record);
    }

    /**
     * 学习规划评测回调（B5）：REQUIRES_NEW 独立事务，任何异常只记日志，
     * 绝不影响判题主流程（同 awardFirstAcQuietly 静默纪律）。
     */
    private void planCallbackQuietly(Record record) {
        try {
            specialtyTrainingService.onJudgeFinished(record.getId());
        } catch (Exception e) {
            log.warn("专项训练评测回调失败 record={}", record.getId(), e);
        }
        try {
            planJudgeService.onJudgeFinished(record.getId());
        } catch (Exception e) {
            log.warn("学习规划评测回调失败（不影响判题） record={} err={}", record.getId(), e.getMessage());
        }
    }

    /**
     * 判提交答案题：读取测试数据目录下各 testcase 的 {@code N.out}（标准答案），
     * 把学生提交的答案文本当作「输出」逐点比对（复用 DiffChecker），按比例给分。
     *
     * <p>无测试数据 / 无标准答案 → SE（题目配置问题，非学生问题），提示友好中文。</p>
     */
    private void judgeAnswer(Record record, Problem problem) throws Exception {
        ProblemData data = loadLatestData(record.getProblemId());
        record.setDataVersion(data == null ? null : data.getVersion());
        if (data == null) {
            markSystemError(record, "系统错误: 题目未配置测试数据（无标准答案），请联系老师");
            return;
        }
        Path dataDir = storage.resolve(data.getStoragePath());
        List<String> expected = discoverExpectedOutputs(dataDir);
        if (expected.isEmpty()) {
            markSystemError(record, "系统错误: 题目测试数据目录没有找到任何标准答案（N.out），请联系老师");
            return;
        }

        // 答案文件：存在 answer-files.json sidecar → 多文件；否则单文件 code.txt（兼容旧单文本）
        Path codeFile = storage.resolve(record.getCodePath());
        if (!Files.isRegularFile(codeFile)) {
            markSystemError(record, "系统错误: 提交的答案文件不存在，无法判题");
            return;
        }
        List<String> answers = AnswerFiles.readContents(codeFile);
        JudgeResult result = AnswerJudge.judgeFiles(expected, answers, null,
                resolveCaseScoreOverrides(data), problemTotalScore(problem),
                SubtaskSupport.parseConfig(data.getSubtaskConfig()));
        applyResult(record, result);
    }

    /** 测试点标准答案文件名正则：N.out 或 N.ans */
    private static final Pattern CASE_OUT_PATTERN = Pattern.compile("^(\\d+)\\.(out|ans)$");

    /**
     * 发现某题数据目录下的所有标准答案（{@code N.out}），按序号数值升序读取内容。
     *
     * @return 标准答案文本列表（按序号升序）；目录不存在或无 {@code N.out} 时为空
     */
    private List<String> discoverExpectedOutputs(Path dataDir) throws Exception {
        if (dataDir == null || !Files.isDirectory(dataDir)) {
            return List.of();
        }
        record CaseOut(int idx, Path path) {
        }
        List<CaseOut> outs = new ArrayList<>();
        // 同号既有 .out 又有 .ans 时优先 .out（用 Map 去重，避免重复计点）
        Map<Integer, Path> byIdx = new HashMap<>();
        try (var stream = Files.list(dataDir)) {
            for (Path p : stream.toList()) {
                Matcher m = CASE_OUT_PATTERN.matcher(p.getFileName().toString());
                if (!m.matches()) {
                    continue;
                }
                int idx = Integer.parseInt(m.group(1));
                boolean isOut = p.getFileName().toString().endsWith(".out");
                Path prev = byIdx.get(idx);
                if (prev == null || (isOut && !prev.getFileName().toString().endsWith(".out"))) {
                    byIdx.put(idx, p);
                }
            }
        }
        for (Map.Entry<Integer, Path> e : byIdx.entrySet()) {
            outs.add(new CaseOut(e.getKey(), e.getValue()));
        }
        outs.sort(Comparator.comparingInt(CaseOut::idx));
        List<String> contents = new ArrayList<>(outs.size());
        for (CaseOut c : outs) {
            contents.add(Files.readString(c.path(), StandardCharsets.UTF_8));
        }
        return contents;
    }

    /** 首次 AC 发币：读域配置，静默失败，绝不干扰判题主流程。 */
    private void awardFirstAcQuietly(Record record) {
        try {
            Problem problem = problemMapper.selectById(record.getProblemId());
            if (problem == null) {
                return;
            }
            // 自己出的题（owner=提交者）首 AC 不发币，防止刷分
            if (problem.getOwnerId() != null
                    && problem.getOwnerId().equals(record.getUserId())) {
                return;
            }
            boolean inContest = record.getContestId() != null;
            coinService.awardFirstAc(record.getUserId(), record.getProblemId(), inContest,
                    record.getContestId(), record.getId());
            // AC 后按累计题数授予成就徽章（幂等、静默失败，不影响判题）
            badgeService.awardAfterAcQuietly(record.getUserId());
        } catch (Exception e) {
            log.warn("首次 AC 发币失败（不影响判题） record={} err={}", record.getId(), e.getMessage());
        }
    }

    /** 分数显示：整数值不显示小数位（如 3 而非 3.0，1.5 保留）。 */
    private static String formatScore(double s) {
        if (s == Math.floor(s) && !Double.isInfinite(s)) {
            return String.valueOf((long) s);
        }
        return String.valueOf(s);
    }

    /** 回写 SE 状态（不抛异常）；SE 也视为终态，仅用于计入 attempt_count。 */
    private void markSystemError(Record record, String message) {
        Long recordId = record.getId();
        try {
            publish(record, () -> recordMapper.finish(recordId, "SE", 0, null, null, message));
        } catch (Exception e) {
            log.error("回写 SE 状态失败 record={}", recordId, e);
        }
        // 「训练」进度事件（SE 仅计 attempt_count，见方案 §4.2）
    }

    /**
     * 比赛模式提交校验未通过（如未按要求写 freopen）：直接判 0 分（WA），不进编译/判题。
     *
     * <p>与提交时的口径一致（提交时校验失败也走「创建一条 0 分记录」）。</p>
     */
    private void markContestModeInvalid(Record record, String message) {
        Long recordId = record.getId();
        try {
            publish(record, () -> recordMapper.finish(recordId, "WA", 0, null, null,
                    "比赛模式提交校验未通过：" + (message == null ? "" : message)));
        } catch (Exception e) {
            log.error("回写比赛模式校验失败状态异常 record={}", recordId, e);
        }
    }

    /**
     * 比赛模式「校验失败」记录重测：保持 0 分 + 重建测试点明细（与提交时创建的一致）。
     *
     * <p>提交时这类记录会插一条 case_idx=1 的明细，message 为校验失败原因；
     * 重测时原明细已被清空，需重新写回，保证展示口径一致。</p>
     */
    private void markContestModeInvalidRejudge(Record record) {
        Long recordId = record.getId();
        try {
            Problem problem = problemMapper.selectById(record.getProblemId());
            int total = problem != null && problem.getTotalScore() != null
                    ? problem.getTotalScore() : 100;
            publish(record, () -> {
                recordMapper.finish(recordId, "WA", 0, 0, 0, null);
                RecordCase rc = new RecordCase();
                rc.setRecordId(recordId);
                rc.setCaseIdx(1);
                rc.setStatus("WA");
                rc.setScore(0);
                rc.setMaxScore(total);
                rc.setTimeMs(0);
                rc.setMemoryKb(0);
                rc.setMessage("比赛模式校验失败：提交内容未通过校验（如目录结构或 freopen 不符合要求）");
                recordCaseMapper.insert(rc);
            });
        } catch (Exception e) {
            log.error("重测比赛模式校验失败记录异常 record={}", recordId, e);
        }
    }

    /** 取某题最新版本的测试数据（按 version 降序取第一条）。 */
    private ProblemData loadLatestData(Long problemId) {
        return problemDataMapper.selectOne(new LambdaQueryWrapper<ProblemData>()
                .eq(ProblemData::getProblemId, problemId)
                .orderByDesc(ProblemData::getVersion)
                .last("LIMIT 1"));
    }

    /** 题目总分（默认 100）：按测试点给分时各点分数分配的依据。 */
    private static int problemTotalScore(Problem problem) {
        Integer total = problem == null ? null : problem.getTotalScore();
        return total == null || total <= 0 ? 100 : total;
    }

    /**
     * 取该题测试数据的「显式每点分数」（可为 null 表示未设置、按总分默认规则分配）。
     * 存于 problem_data.case_scores（JSON 整数数组）。
     */
    private static List<Integer> resolveCaseScoreOverrides(ProblemData data) {
        String json = data == null ? null : data.getCaseScores();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            List<Integer> parsed = CASE_SCORES_MAPPER.readValue(json, new TypeReference<List<Integer>>() {
            });
            return parsed == null || parsed.isEmpty() ? null : parsed;
        } catch (Exception e) {
            log.warn("case_scores 解析失败，回退默认分配: {}", json);
            return null;
        }
    }

    /** 解析 problem_data.case_scores 用的 ObjectMapper。 */
    private static final ObjectMapper CASE_SCORES_MAPPER = new ObjectMapper();

    /**
     * 回写子任务得分汇总（阶段66）到 {@code record.subtask_results}（JSON）。
     * 空列表 → 写 NULL（未配置子任务）。序列化失败不影响主流程。
     */
    private void persistSubtaskResults(Long recordId, List<SubtaskScorer.SubtaskScore> scores) {
        if (scores == null || scores.isEmpty()) {
            return;
        }
        List<SubtaskResultVO> vos = new ArrayList<>(scores.size());
        for (SubtaskScorer.SubtaskScore s : scores) {
            SubtaskResultVO vo = new SubtaskResultVO();
            vo.setId(s.getId());
            vo.setScore(s.getScore());
            vo.setMaxScore(s.getMaxScore());
            vo.setEligible(s.isEligible());
            vos.add(vo);
        }
        try {
            recordMapper.updateSubtaskResults(recordId, CASE_SCORES_MAPPER.writeValueAsString(vos));
        } catch (Exception e) {
            throw new IllegalStateException("子任务结果写入失败", e);
        }
    }

    private String readSource(Record record) throws Exception {
        Path abs = storage.resolve(record.getCodePath());
        return Files.readString(abs, StandardCharsets.UTF_8);
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
