package com.ojtime.web.problem;

import com.ojtime.judge.JudgeService;
import com.ojtime.judge.model.RunRequest;
import com.ojtime.judge.model.RunResult;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.common.ServiceUnavailableException;
import com.ojtime.web.common.TooManyRequestsException;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.clazz.ClazzFeatureService;
import com.ojtime.web.contest.ContestSupport;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.contest.mapper.ContestMapper;
import com.ojtime.web.problem.dto.RunCodeRequest;
import com.ojtime.web.problem.dto.RunCodeResultVO;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.setting.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 自测运行服务（阶段59）。
 *
 * <p>在题目页 IDE 里对代码做「给定输入跑一次」的自测：<b>不落库、不计分、不算提交</b>。
 * 复用正式判题同一套 judge-core isolate 沙箱（编译箱/运行箱分离、同一套语言与编译配置），
 * 只是不做 diff/checker 比对、不改 record 表。</p>
 *
 * <p><b>资源限制</b>：限时 5s、内存 256MB、输出上限 64KB（超出截断并标记）。</p>
 *
 * <p><b>并发控制</b>：</p>
 * <ul>
 *   <li>同一用户同时只能有一个自测在跑（{@link #runningUsers}）；重复请求直接 429。</li>
 *   <li>全局 isolate box 槽位池（默认 <b>1</b> 槽，站内可调 {@code judge.selfrunMaxConcurrent}、
 *       范围 1-8，改完即时生效）：拿到槽位才能跑，槽位耗尽短暂等待后 429，
 *       避免自测与判题调度器互相挤爆小机器。</li>
 * </ul>
 *
 * <p><b>权限</b>：需登录；实名门槛与提交一致（{@code RealnameGateFilter}：实名通过/待审可自测，
 * 未实名/被拒 403）。题目校验与提交同口径——存在且未删除即可（不看可见性，
 * 因为自测不读取任何题目数据）。</p>
 *
 * <p><b>箱位隔离</b>：判题调度器固定用 boxId=0（isolate box 0..2），自测用
 * {@code BOX_BASE=1000} 起的槽位（isolate box 4000..），且 checker 预检用 box 10000，
 * 三者互不冲突。</p>
 */
@Service
public class SelfRunService {

    private static final Logger log = LoggerFactory.getLogger(SelfRunService.class);

    /** 自测时限：5 秒（站长要求） */
    static final int TIME_LIMIT_MS = 5000;

    /** 自测内存上限：256MB（站长要求） */
    static final int MEMORY_LIMIT_KB = 256 * 1024;

    /** 自测输出上限：64KB，超出截断并标记（站长要求） */
    static final int OUTPUT_LIMIT_BYTES = 64 * 1024;

    /** 代码长度上限（字符），防止超大 payload */
    static final int MAX_CODE_CHARS = 100_000;

    /** 输入长度上限（字节） */
    static final int MAX_INPUT_BYTES = 1024 * 1024;

    /** 自测 box 槽位起始编号（与判题调度器 boxId=0 错开） */
    static final int BOX_BASE = 1000;

    /** 等待空闲 box 槽位的最长时长（毫秒），超时返回 429 */
    static final long BOX_POOL_WAIT_MS = 2000L;

    private final JudgeService judgeService;
    private final ProblemMapper problemMapper;
    private final SystemSettingService settingService;
    private final ContestMapper contestMapper;
    private final ClazzFeatureService clazzFeatureService;

    /** 每用户占用标记：同一用户同时只能有一个自测在跑。 */
    private final Set<Long> runningUsers = ConcurrentHashMap.newKeySet();

    /** 自测 box 槽位硬上限（实际可用数由 {@code judge.selfrunMaxConcurrent} 动态控制，1-8）。 */
    private static final int MAX_BOX_SLOTS = 8;

    /**
     * 空闲 box 槽位池（预建 MAX_BOX_SLOTS 个，按动态并发限额发放）。
     * 释放时从头部归还，保证「单槽位」场景下下次仍拿到同一箱位（沿用原语义）。
     */
    private final ConcurrentLinkedDeque<Integer> freeBoxes;

    /** 当前正在运行的自测数（受动态并发限额约束）。 */
    private final AtomicInteger activeRuns = new AtomicInteger(0);

    /** {@code ojtime.selfrun.max-concurrent} 配置默认值（站内无设置时回退）。 */
    private final int maxConcurrentCfg;

    public SelfRunService(JudgeService judgeService,
                          ProblemMapper problemMapper,
                          SystemSettingService settingService,
                          ContestMapper contestMapper,
                          ClazzFeatureService clazzFeatureService,
                          @Value("${ojtime.selfrun.max-concurrent:1}") int maxConcurrent) {
        this.judgeService = judgeService;
        this.problemMapper = problemMapper;
        this.settingService = settingService;
        this.contestMapper = contestMapper;
        this.clazzFeatureService = clazzFeatureService;
        this.maxConcurrentCfg = Math.max(1, Math.min(maxConcurrent, MAX_BOX_SLOTS));
        this.freeBoxes = new ConcurrentLinkedDeque<>();
        for (int i = 0; i < MAX_BOX_SLOTS; i++) {
            this.freeBoxes.add(BOX_BASE + i);
        }
    }

    /**
     * 申请一个 box 槽位：受「站内可调并发」动态限制（{@code judge.selfrunMaxConcurrent}，1-8）。
     * 拿到槽位才能跑；超时返回 {@code null}（调用方转 429）。
     */
    private Integer acquireBox() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BOX_POOL_WAIT_MS);
        while (true) {
            int limit = settingService.getSelfrunMaxConcurrent(maxConcurrentCfg);
            int cur = activeRuns.get();
            if (cur < limit && activeRuns.compareAndSet(cur, cur + 1)) {
                Integer box = freeBoxes.pollFirst();
                if (box != null) {
                    return box;
                }
                // 理论上不会发生（active <= limit <= MAX_BOX_SLOTS，空闲箱足量）
                activeRuns.decrementAndGet();
            }
            if (System.nanoTime() >= deadline) {
                return null;
            }
            Thread.sleep(50L);
        }
    }

    /**
     * 对某题做一次自测运行。
     *
     * @param pid 题目展示编号（校验存在且未删除，404 兜底）
     * @param req 自测请求（语言/代码/输入 + C++ 编译选项）
     * @return 运行结果（CE/RE/TLE/MLE 等仍为 HTTP 200，通过 status 字段表达）
     */
    public RunCodeResultVO run(String pid, RunCodeRequest req) {
        CurrentUser cu = AuthUtils.requireUser();
        validate(req);
        // 校验题目存在且未删除（与提交同口径；自测不读题目数据，故不看可见性）
        resolveProblem(pid);
        boolean bypassOnlineIdeGate = false;
        if (req.getContestId() != null && contestMapper != null) {
            Contest contest = contestMapper.selectById(req.getContestId());
            if (contest != null && !Boolean.TRUE.equals(contest.getDeleted())) {
                boolean running = "running".equals(ContestSupport.computeStatus(contest));
                if (Boolean.TRUE.equals(contest.getArenaEnabled()) || running) {
                    bypassOnlineIdeGate = true;
                }
                if (running && !PermissionService.viewStaff(cu, PermKeys.CONTEST_VIEW_STAFF)) {
                    String allowed = contest.getAllowedLanguages();
                    if (allowed != null && !allowed.isBlank()) {
                        String lang = req.getLanguage() == null ? "" : req.getLanguage().trim().toLowerCase(java.util.Locale.ROOT);
                        boolean ok = false;
                        for (String item : allowed.split(",")) {
                            if (item.trim().equalsIgnoreCase(lang)) {
                                ok = true;
                                break;
                            }
                        }
                        if (!ok) {
                            throw new IllegalArgumentException("本场比赛仅允许使用以下语言运行: " + allowed);
                        }
                    }
                }
            }
        }
        if (!bypassOnlineIdeGate && clazzFeatureService != null) {
            clazzFeatureService.requireOnlineIdeEnabled();
        }

        long userId = cu.id();
        // 每用户并发 1：重复请求直接 429
        if (!runningUsers.add(userId)) {
            throw new TooManyRequestsException("你已有自测在运行，请等待完成后再试");
        }
        Integer boxId = null;
        try {
            boxId = acquireBox();
            if (boxId == null) {
                throw new TooManyRequestsException("自测服务繁忙，请稍后重试");
            }
            String language = normalizeLanguage(req.getLanguage());
            RunRequest run = new RunRequest();
            run.setLanguage(language);
            run.setSourceCode(req.getCode());
            run.setInput(req.getInput());
            run.setTimeLimitMs(TIME_LIMIT_MS);
            run.setMemoryLimitKb(MEMORY_LIMIT_KB);
            run.setOutputLimitBytes(OUTPUT_LIMIT_BYTES);
            if ("cpp".equals(language)) {
                run.setCppStd(resolveCppStd(req.effectiveCppStd()));
                run.setCppOptimize(resolveCppOptimize(req.getOptimize()));
            }
            RunResult result = judgeService.run(run, boxId);
            log.info("自测运行完成 user={} pid={} language={} status={} time={}ms mem={}KB",
                    userId, pid, language, result.getStatus(),
                    result.getTimeMs(), result.getMemoryKb());
            return toVO(result);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException("自测被中断，请重试");
        } finally {
            if (boxId != null) {
                freeBoxes.addFirst(boxId);
                activeRuns.decrementAndGet();
            }
            runningUsers.remove(userId);
        }
    }

    // ------------------------------------------------------------------
    // 校验 / 归一
    // ------------------------------------------------------------------

    private void validate(RunCodeRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("请求体不能为空");
        }
        if (req.getCode() == null || req.getCode().isBlank()) {
            throw new IllegalArgumentException("code 不能为空");
        }
        if (req.getCode().length() > MAX_CODE_CHARS) {
            throw new IllegalArgumentException("代码过长（上限 " + MAX_CODE_CHARS + " 字符）");
        }
        if (req.getInput() != null
                && req.getInput().getBytes(StandardCharsets.UTF_8).length > MAX_INPUT_BYTES) {
            throw new IllegalArgumentException("输入过长（上限 " + (MAX_INPUT_BYTES / 1024) + " KB）");
        }
    }

    /**
     * 校验题目存在且未删除（与 {@code RecordService.resolveProblem} 同口径：只看存在性，
     * 不校可见性——自测不读取任何题目数据）。
     */
    private Problem resolveProblem(String pid) {
        if (pid == null || pid.isBlank()) {
            throw new IllegalArgumentException("需提供题目编号 pid");
        }
        Problem p = problemMapper.selectOne(new LambdaQueryWrapper<Problem>()
                .eq(Problem::getPid, pid)
                .eq(Problem::getDeleted, false));
        if (p == null) {
            throw new ResourceNotFoundException("题目不存在: " + pid);
        }
        return p;
    }

    /** 语言标识归一（与 RecordService.normalizeLanguage 口径一致）。 */
    private String normalizeLanguage(String language) {
        if (language == null || language.isBlank()) {
            return "cpp";
        }
        String l = language.trim().toLowerCase(Locale.ROOT);
        return switch (l) {
            case "cpp", "c++" -> "cpp";
            case "py", "python", "python3" -> "python";
            case "java" -> "java";
            default -> throw new IllegalArgumentException(
                    "不支持的语言: " + language + "，支持列表: cpp/c++, py/python/python3, java");
        };
    }

    /** 校验并归一 C++ 编译标准（与 RecordService.resolveCppStd 口径一致）。 */
    private String resolveCppStd(String raw) {
        List<String> allowed = settingService.getCppAllowedStds();
        String std = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (std.isEmpty()) {
            std = settingService.getCppDefaultStd();
        }
        if (!allowed.contains(std)) {
            throw new IllegalArgumentException(
                    "不支持的 C++ 标准: " + (raw == null ? "" : raw)
                            + "，可选: " + String.join("/", allowed));
        }
        return std;
    }

    /** C++ 是否开启 -O2：缺省（null）时用后台默认（与 RecordService 口径一致）。 */
    private boolean resolveCppOptimize(Boolean requested) {
        return requested != null ? requested : settingService.isCppDefaultOptimize();
    }

    private RunCodeResultVO toVO(RunResult r) {
        RunCodeResultVO vo = new RunCodeResultVO();
        vo.setStatus(r.getStatus() == null ? "SE" : r.getStatus().name());
        vo.setStdout(nullToEmpty(r.getStdout()));
        vo.setStderr(nullToEmpty(r.getStderr()));
        vo.setTimeMs(r.getTimeMs());
        vo.setMemoryKb(r.getMemoryKb());
        vo.setCompileMessage(r.getCompileMessage());
        vo.setTruncated(r.isTruncated());
        return vo;
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }
}
