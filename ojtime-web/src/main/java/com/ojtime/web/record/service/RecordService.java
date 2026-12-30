package com.ojtime.web.record.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.clazz.CampusScope;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.auth.perm.RealnameMasker;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.clazz.ClazzService;
import com.ojtime.web.clazz.TeachingScope;
import com.ojtime.web.config.StorageProperties;
import com.ojtime.web.contest.ContestService;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.limit.ContentLimitService;
import com.ojtime.web.limit.LimitSettings;
import com.ojtime.web.objective.service.ObjectiveDraftService;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.record.dto.AnswerFileDto;
import com.ojtime.web.record.dto.RecordCaseVO;
import com.ojtime.web.record.dto.RecordDetailVO;
import com.ojtime.web.record.dto.RecordListItemVO;
import com.ojtime.web.record.dto.RecordPageVO;
import com.ojtime.web.record.dto.SubmitRequest;
import com.ojtime.web.record.dto.SubtaskResultVO;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.RecordCase;
import com.ojtime.web.record.entity.User;
import com.ojtime.web.record.mapper.RecordCaseMapper;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.message.mute.MuteGuard;
import com.ojtime.web.ratelimit.RateLimitGuard;
import com.ojtime.web.ratelimit.RateScope;
import com.ojtime.web.message.mute.MuteScope;
import com.ojtime.web.record.mapper.UserMapper;
import com.ojtime.web.record.support.AnswerFiles;
import com.ojtime.web.setting.SystemSettingService;
import com.ojtime.web.antiai.service.AntiAiService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * 提交记录服务：创建提交（写 WAITING + 存源码）、查询结果。
 */
@Service
public class RecordService {

    private static final Logger log = LoggerFactory.getLogger(RecordService.class);

    /** 提交答案题答案文本长度上限（字符），超出返回 400 */
    private static final int MAX_ANSWER_CHARS = 100_000;

    private final RecordMapper recordMapper;
    private final RecordCaseMapper recordCaseMapper;
    private final ProblemMapper problemMapper;
    private final ProblemDataStorageService problemData;
    private final UserMapper userMapper;
    private final RealnameMasker realnameMasker;
    private final StorageProperties storage;
    private final ContestService contestService;
    private final SystemSettingService settingService;
    private final RejudgeService rejudgeService;
    private final ObjectiveDraftService objectiveDraftService;
    private final AntiAiService antiAiService;
    private final TeachingScope teachingScope;
    private final CampusScope campusScope;
    private final ClazzService clazzService;
    /** 用于自动识别进行中的 OI 比赛（不带 contestId 提交时补全归属） */
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    public RecordService(RecordMapper recordMapper,
                         RecordCaseMapper recordCaseMapper,
                         ProblemMapper problemMapper,
                         ProblemDataStorageService problemData,
                         UserMapper userMapper,
                         RealnameMasker realnameMasker,
                         StorageProperties storage,
                         ContestService contestService,
                         SystemSettingService settingService,
                         RejudgeService rejudgeService,
                         ObjectiveDraftService objectiveDraftService,
                         AntiAiService antiAiService,
                         TeachingScope teachingScope,
                         ClazzService clazzService,
                         org.springframework.jdbc.core.JdbcTemplate jdbcTemplate,
                         CampusScope campusScope) {
        this.recordMapper = recordMapper;
        this.recordCaseMapper = recordCaseMapper;
        this.problemMapper = problemMapper;
        this.problemData = problemData;
        this.userMapper = userMapper;
        this.realnameMasker = realnameMasker;
        this.storage = storage;
        this.contestService = contestService;
        this.settingService = settingService;
        this.rejudgeService = rejudgeService;
        this.objectiveDraftService = objectiveDraftService;
        this.antiAiService = antiAiService;
        this.teachingScope = teachingScope;
        this.clazzService = clazzService;
        this.jdbcTemplate = jdbcTemplate;
        this.campusScope = campusScope;
    }

    /**
     * 创建提交：校验题目、写 record（WAITING）、保存源码文件。
     *
     * @return 新提交的详情（正常排队或已取消）
     */
    @Transactional
    public RecordDetailVO submit(SubmitRequest req) {
        Problem problem = resolveProblem(req);
        // 客观题：code 为 YAML 答案文本，language 固定为 '_'，不走编译器判题
        boolean objective = "objective".equalsIgnoreCase(problem.getType());
        boolean answer = "answer".equalsIgnoreCase(problem.getType());
        String language;
        // 提交答案题：多文件答案（阶段64，仅 answer 题有效）
        List<AnswerFiles.Entry> answerFiles = null;
        if (objective) {
            requireCode(req);
            language = "_";
        } else if (answer) {
            // 提交答案题：只接受 language=answer 的答案文本提交
            if (!"answer".equals(normalizeLangTag(req.getLanguage()))) {
                throw new IllegalArgumentException("该题为提交答案题，请以 answer 方式提交答案文本");
            }
            if (req.getFiles() != null && !req.getFiles().isEmpty()) {
                // 多文件方式提交
                answerFiles = validateAnswerFiles(req.getFiles());
            } else {
                // 兼容旧单文本提交
                requireCode(req);
                if (req.getCode().length() > MAX_ANSWER_CHARS) {
                    throw new IllegalArgumentException("答案过长（上限 " + MAX_ANSWER_CHARS + " 字符）");
                }
            }
            language = "answer";
        } else {
            // 非提交答案题：拒绝以 answer 方式提交（避免绕过题型约束）
            if ("answer".equals(normalizeLangTag(req.getLanguage()))) {
                throw new IllegalArgumentException("该题不是提交答案题，不能以 answer 方式提交");
            }
            requireCode(req);
            language = normalizeLanguage(req.getLanguage());
        }
        ContentLimitService.check(LimitSettings.RECORD_CODE, req.getCode());
        User user = resolveCurrentUser();
        Contest submitContest = null;
        Long resolvedContestId = null;
        // 归属比赛：校验参与与时间窗（若有 contestId）
        if (req.getContestId() != null) {
            submitContest = contestService.validateContestSubmit(req.getContestId(), problem.getId());
            validateContestLanguage(submitContest, req.getLanguage(), AuthUtils.requireUser());
            resolvedContestId = req.getContestId();
        } else {
            // 未传 contestId：服务端自主识别该题挂载的「进行中比赛」。
            // 目的：1) 补全归属，让盲测生效（否则能看到 AC/WA）；
            //       2) 校验参赛资格 —— 非参赛者不得提交比赛题。
            Long runningCid = resolveRunningContestId(problem.getId(), user.getId());
            if (runningCid != null) {
                boolean staff = PermissionService.has(AuthUtils.requireUser(), PermKeys.PROBLEM_VIEW_STAFF);
                Contest runningContest = contestService.findByIdOrNull(runningCid);
                if (staff) {
                    // 教师/管理员：允许提交，但不挂比赛（不污染比赛成绩）
                } else if (contestService.isEligibleFor(runningContest, user.getId())) {
                    validateContestLanguage(runningContest, req.getLanguage(), AuthUtils.requireUser());
                    submitContest = runningContest;
                    resolvedContestId = runningCid;
                } else {
                    throw new AccessDeniedException(
                            "该题目正在比赛中，仅参赛选手可以提交");
                }
            }
        }
        // 开启竞赛模式（arena_enabled=true）的比赛，允许直接使用竞赛 IDE 提交，不看学生备赛状态
        boolean arenaBypass = submitContest != null && Boolean.TRUE.equals(submitContest.getArenaEnabled());
        // 备赛状态硬校验：备赛学生必须走比赛模式（文件夹上传）提交，
        // 禁止通过普通提交接口（含在线 IDE）绕过。
        if (!arenaBypass && Boolean.TRUE.equals(user.getContestMode()) && !Boolean.TRUE.equals(req.getContestMode())) {
            throw new IllegalArgumentException("你处于备赛模式，请按比赛要求以「文件夹上传」方式提交");
        }
        MuteGuard.check(user.getId(), MuteScope.RECORD);
        RateLimitGuard.check(user.getId(), RateScope.RECORD);

        Record record = new Record();
        record.setProblemId(problem.getId());
        if (resolvedContestId != null) {
            record.setContestId(resolvedContestId);
        }
        problemData.requireReady(problem);
        record.setUserId(user.getId());
        record.setLanguage(language);
        // C++ 编译参数（仅对 cpp 生效，其他语言忽略）：标准白名单校验 + 默认值兜底
        if ("cpp".equals(language)) {
            record.setStd(resolveCppStd(req.getStd()));
            record.setOptimize(resolveCppOptimize(req.getOptimize()));
        }
        record.setStatus("WAITING");
        record.setScore(0);
        // code_path 先占位，拿到自增 id 后再回填
        record.setCodePath("pending");
        // 比赛模式标记（备赛状态提交）
        record.setContestMode(Boolean.TRUE.equals(req.getContestMode()));
        recordMapper.insert(record);

        // 保存源码到 storage：submissions/{id}/code.{ext}
        String ext = switch (language) {
            case "python" -> "py";
            case "_" -> "yaml";
            case "answer" -> "txt";
            default -> language;
        };
        String relative = "submissions/" + record.getId() + "/code." + ext;
        Path abs = storage.resolve(relative);
        try {
            Files.createDirectories(abs.getParent());
            if (answerFiles != null) {
                // 多文件答案：code.txt 存可读渲染（展示用），sidecar JSON 存结构化数据（判题用）
                Files.writeString(abs, AnswerFiles.render(answerFiles), StandardCharsets.UTF_8);
                Files.writeString(AnswerFiles.sidecarPath(abs), AnswerFiles.toJson(answerFiles), StandardCharsets.UTF_8);
            } else {
                Files.writeString(abs, req.getCode(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            throw new IllegalStateException("保存源码失败: " + e.getMessage(), e);
        }
        record.setCodePath(relative);
        recordMapper.updateById(record);

        // 防 AI 作弊检测：命中后记录并发送强制警告
        antiAiService.detectAndPunish(problem.getId(), record.getId(), user.getId(),
                record.getContestId(), req.getCode());

        // 阶段67：提交成功后清除本人该题的客观题作答草稿（跨设备同步的收尾）；失败不影响提交
        objectiveDraftService.clearQuietly(user.getId(), problem.getId());

        log.info("提交创建成功 record={} problem={} language={} user={}", record.getId(), problem.getPid(), language, user.getUsername());
        return getRecord(record.getId());
    }

    /**
     * 取消成绩 / 恢复成绩（作废某条提交）：管理员或教师（record.view.staff）。
     *
     * <p>取消后该条不计入榜单/统计（榜单查询已过滤 canceled），记录保留可恢复。
     * 取消除：将同题同人同比赛的其它查询不受影响，仅本条生效。</p>
     */
    @Audit(action = "record.cancel", targetType = "record", idArg = 0)
    @Transactional
    public RecordDetailVO cancelScore(Long id, boolean canceled) {
        CurrentUser cu = PermissionService.requireAny(PermKeys.RECORD_SCORE_MANAGE, PermKeys.RECORD_SCORE_MANAGE_CAMPUS);
        Record record = recordMapper.selectOne(new LambdaQueryWrapper<Record>()
                .eq(Record::getId, id).last("FOR UPDATE"));
        if (record == null) {
            throw new ResourceNotFoundException("提交记录不存在: " + id);
        }
        if (!canManageScore(cu, record)) {
            throw new AccessDeniedException("只能处理本人负责的作业或比赛成绩");
        }
        boolean wasCanceled = Boolean.TRUE.equals(record.getCanceled());
        if (wasCanceled && antiAiService.hasActiveCancellation(id)) {
            if (!canceled) {
                throw new IllegalArgumentException("该提交因 AI 违规已取消，请先撤销对应的 AI 违规记录");
            }
            return getRecord(id);
        }
        record.setCanceled(canceled);
        if (canceled) {
            if (!wasCanceled) {
                // 首次取消：暂存原值，并把展示字段改为作废态（所有读取处自然显示「已取消」）
                record.setOrigStatus(record.getStatus());
                record.setOrigScore(record.getScore());
                record.setOrigTimeMs(record.getTimeMs());
                record.setOrigMemoryKb(record.getMemoryKb());
            }
            record.setCanceled(true);
            record.setStatus("CANCELED");
            record.setScore(0);
            record.setTimeMs(null);
            record.setMemoryKb(null);
            record.setCanceledAt(OffsetDateTime.now());
            record.setCanceledBy(cu.id());
        } else {
            // 恢复：从暂存还原
            if (record.getOrigStatus() != null) {
                record.setStatus(record.getOrigStatus());
            }
            if (record.getOrigScore() != null) {
                record.setScore(record.getOrigScore());
            }
            record.setTimeMs(record.getOrigTimeMs());
            record.setMemoryKb(record.getOrigMemoryKb());
            record.setCanceled(false);
            record.setCanceledAt(null);
            record.setCanceledBy(null);
            record.setOrigStatus(null);
            record.setOrigScore(null);
            record.setOrigTimeMs(null);
            record.setOrigMemoryKb(null);
        }
        recordMapper.updateById(record);
        return getRecord(id);
    }

    /**
     * 重测（重新评测）某条提交：重置为 WAITING + 清空逐点明细，
     * 由调度器下一轮自动重新判题。仅管理员（{@code judge.rejudge}）。
     *
     * <p>重置逻辑与留痕统一走 {@link RejudgeService#rejudgeRecord}。</p>
     */
    @Audit(action = "judge.rejudge.record", targetType = "record", idArg = 0)
    @Transactional
    public RecordDetailVO rejudge(Long id) {
        PermissionService.requireAny(PermKeys.JUDGE_REJUDGE, PermKeys.RECORD_REJUDGE_CAMPUS);
        Record record = recordMapper.selectOne(new LambdaQueryWrapper<Record>()
                .eq(Record::getId, id).last("FOR UPDATE"));
        if (record == null) {
            throw new ResourceNotFoundException("提交记录不存在: " + id);
        }
        // 多校区改造 R6c：校区级只能重测本校区学生的提交
        if (!campusScope.withinCampus(com.ojtime.web.auth.AuthUtils.currentUser(),
                campusScope.campusIdOf(record.getUserId()), PermKeys.RECORD_VIEW_SCHOOL)) {
            throw new AccessDeniedException("无权重测其他校区学生的提交");
        }
        if ("JUDGING".equals(record.getStatus())) {
            throw new IllegalArgumentException("该提交正在判题中，请稍后再试");
        }
        // 清空旧明细 + 重置状态（交由调度器重新拉取），并写重测日志
        rejudgeService.rejudgeRecord(record);
        return getRecord(id);
    }

    /**
     * 教师/管理员能否查看他人的提交（多校区改造 P3）。
     *
     * <p>校区级（record.view.staff）= 本校区学生的提交；校级（record.view.school）= 全校。
     * 本人提交走调用方的 self 分支，不经这里。</p>
     */
    private boolean staffCanView(CurrentUser cu, Record record) {
        if (cu == null || !PermissionService.viewStaff(cu, PermKeys.RECORD_VIEW_STAFF)) {
            return false;
        }
        if (campusScope.canCross(cu, PermKeys.RECORD_VIEW_SCHOOL)) {
            return true;
        }
        Long own = campusScope.campusIdOf(cu);
        if (own == null) {
            return false;
        }
        return own.equals(campusScope.campusIdOf(record.getUserId()));
    }

    private boolean canManageScore(CurrentUser user, Record record) {
        boolean general = PermissionService.has(user, PermKeys.RECORD_SCORE_MANAGE);
        boolean campusOnly = PermissionService.has(user, PermKeys.RECORD_SCORE_MANAGE_CAMPUS);
        if (!general && !campusOnly) return false;
        if (!PermissionService.has(user, PermKeys.RECORD_VIEW_STAFF)) return false;
        if (general && campusScope.canCross(user, PermKeys.RECORD_VIEW_SCHOOL)) return true;
        if (!staffCanView(user, record)) return false;
        if (campusOnly) {
            Long ownCampus = campusScope.campusIdOf(user);
            return ownCampus != null && ownCampus.equals(campusScope.campusIdOf(record.getUserId()));
        }
        if (user.hasPermission(PermKeys.IDENTITY_ADMIN)) return true;
        if (record.getContestId() == null) return false;
        Contest contest = contestService.findByIdOrNull(record.getContestId());
        if (contest == null || Boolean.TRUE.equals(contest.getDeleted())) return false;
        if (user.id().equals(contest.getOwnerId())) return true;
        var classes = teachingScope.classes(user);
        if (classes.isEmpty()) return false;
        return jdbcTemplate.queryForList("""
                SELECT cm.clazz_id FROM clazz_member cm
                WHERE cm.user_id = ? AND (
                    cm.clazz_id = ?
                    OR EXISTS (SELECT 1 FROM contest_clazz cc
                               WHERE cc.contest_id = ? AND cc.clazz_id = cm.clazz_id)
                )
                """, Long.class, record.getUserId(), contest.getClazzId(), contest.getId())
                .stream().anyMatch(classes::contains);
    }

    /**
     * 查询提交详情（总状态 + 逐点明细）。
     */
    public RecordDetailVO getRecord(Long id) {
        Record record = recordMapper.selectById(id);
        if (record == null) {
            throw new ResourceNotFoundException("提交记录不存在: " + id);
        }
        // 权限规则：学生只能查自己的提交；教师/管理员可查所有
        CurrentUser cu = AuthUtils.currentUser();
        if (cu != null && !staffCanView(cu, record)
                && !record.getUserId().equals(cu.id())) {
            throw new AccessDeniedException("无权查看他人的提交");
        }
        List<RecordCase> cases = recordCaseMapper.selectList(
                new LambdaQueryWrapper<RecordCase>()
                        .eq(RecordCase::getRecordId, id)
                        .orderByAsc(RecordCase::getCaseIdx));

        RecordDetailVO vo = new RecordDetailVO();
        vo.setId(record.getId());
        vo.setProblemId(record.getProblemId());
        vo.setContestId(record.getContestId());
        vo.setUserId(record.getUserId());
        User submitter = userMapper.selectById(record.getUserId());
        if (submitter != null) {
            vo.setUsername(submitter.getUsername());
            vo.setRealname(realnameMasker.mask(submitter.getRealname(), submitter.getId()));
        }
        vo.setLanguage(record.getLanguage());
        vo.setStd(record.getStd());
        vo.setOptimize(record.getOptimize());
        vo.setStatus(record.getStatus());
        vo.setScore(record.getScore());
        vo.setTimeMs(record.getTimeMs());
        vo.setMemoryKb(record.getMemoryKb());
        vo.setCompilerMsg(record.getCompilerMsg());
        vo.setCreatedAt(record.getCreatedAt());
        vo.setJudgedAt(record.getJudgedAt());
        vo.setDataVersion(record.getDataVersion());
        vo.setRejudgeCount(record.getRejudgeCount());
        vo.setLastRejudgeAt(record.getLastRejudgeAt());
        vo.setCanManageScore(canManageScore(cu, record));
        vo.setCanceled(Boolean.TRUE.equals(record.getCanceled()));
        vo.setCanceledAt(record.getCanceledAt());
        vo.setContestMode(Boolean.TRUE.equals(record.getContestMode()));

        // 源码可见性：提交者本人 + 教师/管理员（record.view.staff）可看，
        // 其余一律不返回源码（防止学生互看抄代码）。
        boolean owner = cu != null && record.getUserId().equals(cu.id());
        boolean staff = staffCanView(cu, record);
        if (owner || staff) {
            vo.setAiCanceled(Boolean.TRUE.equals(record.getCanceled())
                    && antiAiService.hasActiveCancellation(record.getId()));
            vo.setCode(readCode(record));
            // 源码若来自「代码草稿」恢复（非用户真实提交时的版本），标记给前端提示
            vo.setCodeRestored(Integer.valueOf(1).equals(record.getCodeRestored()));
        }

        Problem problem = problemMapper.selectById(record.getProblemId());
        if (problem != null) {
            vo.setProblemPid(problem.getPid());
            vo.setProblemTitle(problem.getTitle());
            // 阶段168：题目存在且未删除时填充难度（deleted 视为无难度）
            if (!Boolean.TRUE.equals(problem.getDeleted())) {
                vo.setDifficulty(problem.getDifficulty());
            }
        }

        if (Boolean.TRUE.equals(vo.getAiCanceled())) {
            vo.setCompilerMsg(null);
            vo.setJudgedAt(null);
            vo.setDataVersion(null);
            return vo;
        }
        for (RecordCase c : cases) {
            RecordCaseVO cvo = new RecordCaseVO();
            cvo.setCaseIdx(c.getCaseIdx());
            cvo.setStatus(c.getStatus());
            cvo.setScore(c.getScore());
            cvo.setMaxScore(c.getMaxScore());
            cvo.setTimeMs(c.getTimeMs());
            cvo.setMemoryKb(c.getMemoryKb());
            cvo.setMessage(c.getMessage());
            cvo.setSubtaskId(c.getSubtaskId());
            vo.getCases().add(cvo);
        }
        vo.setSubtaskResults(parseSubtaskResults(record.getSubtaskResults()));
        applyOiBlindMask(vo, record, staff);
        return vo;
    }

    /**
     * OI 进行中「盲测」保护（阶段180）：选手查看自己<b>某场 OI 比赛进行中</b>的提交时，
     * 屏蔽判题结果（状态/得分/逐点/编译信息/用时/内存），只保留代码等提交本身信息。
     *
     * <p>仅对「OI 赛制且未结束」的比赛记录、且查看者<b>非 staff</b>时生效。
     * 比赛结束（now &gt;= endAt）后自动解除；staff（教师/管理员）始终可见完整结果。</p>
     */
    private void applyOiBlindMask(RecordDetailVO vo, Record record, boolean staff) {
        if (staff || record.getContestId() == null) {
            return;
        }
        Contest contest = contestService.findByIdOrNull(record.getContestId());
        if (contest == null || !"OI".equalsIgnoreCase(contest.getRule())) {
            return;
        }
        // 未结束（endAt 为空视为不封顶、仍进行中）→ 盲测
        OffsetDateTime endAt = contest.getEndAt();
        boolean ongoing = endAt == null || OffsetDateTime.now().isBefore(endAt);
        if (!ongoing) {
            return;
        }
        vo.setStatus(null);
        vo.setScore(0);
        vo.setTimeMs(null);
        vo.setMemoryKb(null);
        vo.setCompilerMsg(null);
        vo.setJudgedAt(null);
        vo.setDataVersion(null);
        vo.setCases(new ArrayList<>());
        vo.setSubtaskResults(new ArrayList<>());
        // 告知前端「处于盲测」，避免直接展示空结果/误认为仍在判题
        vo.setBlind(true);
    }

    /** 解析 record.subtask_results（JSON）；null / 非法 / 空 → 空列表。 */
    private static List<SubtaskResultVO> parseSubtaskResults(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<SubtaskResultVO> parsed = SUBTASK_MAPPER.readValue(json, new TypeReference<List<SubtaskResultVO>>() {
            });
            return parsed == null ? new ArrayList<>() : parsed;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /** 解析 record.subtask_results 用的 ObjectMapper。 */
    private static final ObjectMapper SUBTASK_MAPPER = new ObjectMapper();

    /**
     * 读取提交源码 / 答案文本。
     *
     * <p>{@code code_path} 为相对 storage root 的路径（与 {@code ProblemDataService} 一致）。
     * 文件不存在或读取失败时不抛异常，返回 null 并记 warn 日志。</p>
     */
    private String readCode(Record record) {
        String codePath = record.getCodePath();
        if (codePath == null || codePath.isBlank() || "pending".equals(codePath)) {
            return null;
        }
        Path path = storage.resolve(codePath);
        try {
            if (!Files.exists(path)) {
                log.warn("提交源码文件不存在 record={} path={}", record.getId(), path);
                return null;
            }
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.warn("读取提交源码失败 record={} path={}: {}", record.getId(), path, e.getMessage());
            return null;
        }
    }

    /**
     * 分页查询提交记录列表（「我的提交」）。
     *
     * <p>权限规则（阶段48：按权限点，不再看档位）：无 {@link PermKeys#RECORD_VIEW_STAFF} 权限点者
     * 只能看自己的提交；持有该点者（教师/管理员或自定义角色）可看全部
     * （与 {@link #getRecord} 保持一致）。
     * TODO: 教师全量视图目前与管理员相同，后续如需按「班级成员」进一步收敛可在此扩展。</p>
     *
     * @param status    可选，按判题状态筛选（忽略大小写）
     * @param problemId 可选，按题目 id 筛选
     */
    /**
     * 分页查询提交记录列表（「我的提交」/「某人的提交」）。
     *
     * <p>权限规则（172 扩展）：</p>
     * <ul>
     *   <li>不传 {@code userId}：无 {@link PermKeys#RECORD_VIEW_STAFF} 者只看自己；
     *       持有该点者（教师/管理员）看全部（保持既有行为）。</li>
     *   <li>传 {@code userId}：查看指定用户——目标用户「公开提交记录」（records_public=true，默认）
     *       则任意登录用户可看；不公开则仅本人或教师/管理员可看，否则 403。
     *       教师/管理员无视隐私开关（风控需要）。</li>
     * </ul>
     *
     * @param status    可选，按判题状态筛选（忽略大小写）
     * @param problemId 可选，按题目 id 筛选
     * @param language  可选，按语言筛选（cpp/python/java 等，忽略大小写）
     * @param keyword   可选，按题号 pid 或题名模糊匹配
     * @param from      可选，提交时间下界（含，按服务器时区当日 00:00:00）
     * @param to        可选，提交时间上界（含，按服务器时区当日 23:59:59.999）
     * @param userId    可选，查看指定用户的提交（隐私开关见上）
     * @param contestId 可选，按比赛/作业 ID 精确筛选（阶段175）
     * @param clazzId   可选，按当前教学班成员筛选，需具备查看他人代码权限及班级可见权限
     */
    public RecordPageVO list(long page, long size, String status, Long problemId,
                             String language, String keyword, LocalDate from, LocalDate to,
                             Long userId, Long contestId, Long clazzId) {
        CurrentUser cu = AuthUtils.requireUser();
        boolean privileged = PermissionService.viewStaff(cu, PermKeys.RECORD_VIEW_STAFF);

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<Record> qw = new LambdaQueryWrapper<>();
        // 校区（多校区改造 P3）：校区级教师只看本校区学生的提交；校级（record.view.school）看全校
        if (privileged && !campusScope.canCross(cu, PermKeys.RECORD_VIEW_SCHOOL)) {
            Long own = campusScope.campusIdOf(cu);
            if (own != null) {
                qw.apply("user_id IN (SELECT id FROM users WHERE campus_id = {0})", own);
            } else {
                qw.eq(Record::getUserId, cu.id());
            }
        }
        if (clazzId != null) {
            if (!privileged) {
                throw new AccessDeniedException("无权按班级筛选提交");
            }
            clazzService.requireVisible(clazzId);
            qw.apply("user_id IN (SELECT user_id FROM clazz_member WHERE clazz_id = {0})", clazzId);
        }
        if (userId != null) {
            User target = userMapper.selectById(userId);
            if (target == null) {
                throw new ResourceNotFoundException("用户不存在: id=" + userId);
            }
            boolean self = userId.equals(cu.id());
            boolean staffInScope = privileged
                    && campusScope.withinCampus(cu, target.getCampusId(), PermKeys.RECORD_VIEW_SCHOOL);
            if (!self && !staffInScope && !isRecordsPublic(target)) {
                throw new AccessDeniedException("该用户未公开提交记录");
            }
            qw.eq(Record::getUserId, userId);
        } else if (!privileged) {
            qw.eq(Record::getUserId, cu.id());
        }
        if (status != null && !status.isBlank()) {
            qw.eq(Record::getStatus, status.trim().toUpperCase(Locale.ROOT));
        }
        if (problemId != null) {
            qw.eq(Record::getProblemId, problemId);
        }
        if (contestId != null) {
            // 按比赛/作业 ID 精确筛选（阶段175）
            qw.eq(Record::getContestId, contestId);
        }
        if (language != null && !language.isBlank()) {
            qw.eq(Record::getLanguage, language.trim().toLowerCase(Locale.ROOT));
        }
        if (keyword != null && !keyword.isBlank()) {
            // 题号 pid 或题名模糊匹配（参数化占位符，防注入）
            String kw = "%" + keyword.trim() + "%";
            qw.apply("problem_id IN (SELECT id FROM problem WHERE pid ILIKE {0} OR title ILIKE {0})", kw);
        }
        if (from != null || to != null) {
            ZoneId zone = ZoneId.systemDefault();
            if (from != null) {
                qw.ge(Record::getCreatedAt, from.atStartOfDay(zone).toOffsetDateTime());
            }
            if (to != null) {
                qw.le(Record::getCreatedAt, to.atTime(LocalTime.MAX).atZone(zone).toOffsetDateTime());
            }
        }
        qw.orderByDesc(Record::getId);

        Page<Record> result = recordMapper.selectPage(new Page<>(p, s), qw);

        List<Record> records = result.getRecords();
        List<Long> problemIds = records.stream().map(Record::getProblemId).distinct().toList();
        Map<Long, Problem> problemMap = problemIds.isEmpty()
                ? Map.of()
                : problemMapper.selectBatchIds(problemIds).stream()
                        .collect(Collectors.toMap(Problem::getId, pr -> pr));

        // 阶段182：批量取提交人（用户名 + 按隐私规则裁剪的真名）
        List<Long> userIds = records.stream().map(Record::getUserId).distinct().toList();
        Map<Long, User> userMap = userIds.isEmpty()
                ? Map.of()
                : userMapper.selectBatchIds(userIds).stream()
                        .collect(Collectors.toMap(User::getId, u -> u));

        RecordPageVO vo = new RecordPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        for (Record r : records) {
            RecordListItemVO item = new RecordListItemVO();
            item.setId(r.getId());
            item.setRecordId(r.getId());
            item.setProblemId(r.getProblemId());
            item.setUserId(r.getUserId());
            User ru = userMap.get(r.getUserId());
            if (ru != null) {
                item.setUsername(ru.getUsername());
                item.setRealname(realnameMasker.mask(ru.getRealname(), ru.getId()));
                item.setFlaggedCheater(Boolean.TRUE.equals(ru.getFlaggedCheater()));
            }
            item.setLanguage(r.getLanguage());
            item.setStatus(r.getStatus());
            item.setScore(r.getScore());
            item.setTimeMs(r.getTimeMs());
            item.setMemoryKb(r.getMemoryKb());
            item.setCreatedAt(r.getCreatedAt());
            item.setContestId(r.getContestId());
            Problem pr = problemMap.get(r.getProblemId());
            if (pr != null) {
                item.setProblemPid(pr.getPid());
                item.setProblemTitle(pr.getTitle());
            }
            vo.getItems().add(item);
        }
        // 阶段180+：OI 进行中盲测 / 赛中隐藏榜单 / 封榜——非 staff 时屏蔽对应提交结果
        maskOiRunningList(vo, privileged, cu.id());
        return vo;
    }

    /**
     * OI 进行中「盲测」保护 & 赛中隐藏榜单/封榜保护（列表）。
     *
     * <p>1) OI 赛制进行中：对所有非 staff 用户（含本人）屏蔽 status/score/time/memory；
     * 2) 赛中隐藏榜单（show_ranking=false）或处于封榜窗口（lockAt <= now < endAt）：
     *    对非 staff 用户查看<b>他人</b>的比赛提交时屏蔽结果，防止通过 /api/records 绕过榜单限制。</p>
     */
    private void maskOiRunningList(RecordPageVO vo, boolean privileged, Long viewerUserId) {
        if (privileged) {
            return;
        }
        List<Long> cids = vo.getItems().stream()
                .map(RecordListItemVO::getContestId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        if (cids.isEmpty()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        Set<Long> blindCids = new HashSet<>();
        Set<Long> hiddenOtherCids = new HashSet<>();
        for (Long cid : cids) {
            Contest contest = contestService.findByIdOrNull(cid);
            if (contest == null) {
                continue;
            }
            boolean started = contest.getBeginAt() == null || !now.isBefore(contest.getBeginAt());
            boolean notEnded = contest.getEndAt() == null || now.isBefore(contest.getEndAt());
            if (!notEnded) {
                continue;
            }
            if ("OI".equalsIgnoreCase(contest.getRule())) {
                blindCids.add(cid);
            }
            if (started) {
                boolean hideRanking = Boolean.FALSE.equals(contest.getShowRanking());
                boolean frozen = contest.getLockAt() != null && !now.isBefore(contest.getLockAt());
                if (hideRanking || frozen) {
                    hiddenOtherCids.add(cid);
                }
            }
        }
        if (blindCids.isEmpty() && hiddenOtherCids.isEmpty()) {
            return;
        }
        for (RecordListItemVO item : vo.getItems()) {
            Long cid = item.getContestId();
            if (cid == null) {
                continue;
            }
            boolean maskSelfOrOther = blindCids.contains(cid);
            boolean maskOther = hiddenOtherCids.contains(cid)
                    && (viewerUserId == null || !viewerUserId.equals(item.getUserId()));
            if (maskSelfOrOther || maskOther) {
                item.setStatus(null);
                item.setScore(null);
                item.setTimeMs(null);
                item.setMemoryKb(null);
                item.setBlind(true);
            }
        }
    }

    /** 提交记录是否公开（172）：null 视为公开（与列默认 true 一致）。 */
    static boolean isRecordsPublic(User user) {
        return user == null || user.getRecordsPublic() == null
                || Boolean.TRUE.equals(user.getRecordsPublic());
    }

    /**
     * 比赛模式校验失败：直接创建一条 WA/0 分记录，注明失败原因（不进入编译/判题）。
     *
     * <p>用于目录结构错误或 freopen 缺失/不匹配的情况。学生可在提交记录中看到失败原因。</p>
     */
    @Transactional
    public RecordDetailVO createContestModeFailRecord(Long problemId, Long contestId, String failReason) {
        User user = resolveCurrentUser();
        MuteGuard.check(user.getId(), MuteScope.RECORD);
        Problem problem = problemMapper.selectById(problemId);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + problemId);
        }

        Record record = new Record();
        record.setProblemId(problemId);
        if (contestId != null) {
            contestService.validateContestSubmit(contestId, problemId);
            record.setContestId(contestId);
        }
        record.setUserId(user.getId());
        record.setLanguage("cpp");
        record.setStatus("WA");
        record.setScore(0);
        record.setTimeMs(0);
        record.setMemoryKb(0);
        record.setContestMode(true);
        record.setCodePath("contest_mode_failed");
        record.setJudgedAt(OffsetDateTime.now());
        recordMapper.insert(record);

        // 加一个测试点，说明失败原因
        RecordCase rc = new RecordCase();
        rc.setRecordId(record.getId());
        rc.setCaseIdx(1);
        rc.setStatus("WA");
        rc.setScore(0);
        rc.setMaxScore(problem.getTotalScore() == null ? 100 : problem.getTotalScore());
        rc.setTimeMs(0);
        rc.setMemoryKb(0);
        rc.setMessage("比赛模式校验失败：" + failReason);
        recordCaseMapper.insert(rc);

        log.info("比赛模式提交校验失败 record={} user={} reason={}",
                record.getId(), user.getUsername(), failReason);
        return getRecord(record.getId());
    }

    // ------------------------------------------------------------------
    // 内部辅助
    // ------------------------------------------------------------------

    /**
     * 校验并归一 C++ 编译标准：为空取后台默认；必须在后台允许集合内，否则 400。
     */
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

    /** C++ 是否开启 -O2：缺省（null）时用后台默认。 */
    private boolean resolveCppOptimize(Boolean requested) {
        return requested != null ? requested : settingService.isCppDefaultOptimize();
    }

    /** 校验 code 非空（编程题 / 客观题 / 单文本答案共用）。 */
    private static void requireCode(SubmitRequest req) {
        if (req.getCode() == null || req.getCode().isBlank()) {
            throw new IllegalArgumentException("code 不能为空");
        }
    }

    /**
     * 校验并归一提交答案题的多文件答案（阶段64）。
     *
     * <p>规则：最多 {@link AnswerFiles#MAX_FILES} 个；单个文件内容不超过
     * {@link AnswerFiles#MAX_FILE_CHARS} 字符；合计不超过 {@link AnswerFiles#MAX_TOTAL_CHARS} 字符；
     * 文件名为空时由渲染层给默认名；全为空白内容的文件会被忽略；至少需一个非空文件。</p>
     */
    private static List<AnswerFiles.Entry> validateAnswerFiles(List<AnswerFileDto> files) {
        if (files.size() > AnswerFiles.MAX_FILES) {
            throw new IllegalArgumentException("答案文件数量不能超过 " + AnswerFiles.MAX_FILES + " 个");
        }
        List<AnswerFiles.Entry> entries = new ArrayList<>();
        int total = 0;
        for (AnswerFileDto f : files) {
            if (f == null) {
                continue;
            }
            String content = f.getContent();
            if (content == null || content.isBlank()) {
                // 忽略空文件
                continue;
            }
            if (content.length() > AnswerFiles.MAX_FILE_CHARS) {
                throw new IllegalArgumentException(
                        "单个答案文件过长（上限 " + AnswerFiles.MAX_FILE_CHARS + " 字符）");
            }
            String name = f.getName() == null ? "" : f.getName().trim();
            if (name.length() > AnswerFiles.MAX_NAME_LENGTH) {
                throw new IllegalArgumentException(
                        "答案文件名不能超过 " + AnswerFiles.MAX_NAME_LENGTH + " 字符");
            }
            total += content.length();
            if (total > AnswerFiles.MAX_TOTAL_CHARS) {
                throw new IllegalArgumentException(
                        "答案文件合计过长（上限 " + AnswerFiles.MAX_TOTAL_CHARS + " 字符）");
            }
            entries.add(new AnswerFiles.Entry(name.isEmpty() ? null : name, content));
        }
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("请至少提交一个非空答案文件");
        }
        return entries;
    }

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

    /** 语言标识归一（小写、去空白），用于题型匹配校验（answer 判定）。 */
    private static String normalizeLangTag(String language) {
        return language == null ? "" : language.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * 服务端自主识别：该题挂载在哪个「进行中（已开赛且未结束）」的比赛里。
     *
     * <p>不区分赛制，因为任何进行中的比赛都不应允许非参赛者提交。
     * 多场比赛同时挂同一题时取最早开赛的一场。</p>
     *
     * @return 比赛 id；无则 null
     */
    private Long resolveRunningContestId(Long problemId, Long userId) {
        if (problemId == null) {
            return null;
        }
        try {
            List<Long> cids = jdbcTemplate.queryForList(
                    "SELECT cp.contest_id FROM contest_problem cp "
                            + "JOIN contest c ON c.id = cp.contest_id "
                            + "WHERE cp.problem_id = ? AND c.deleted = false "
                            + "AND (c.begin_at IS NULL OR c.begin_at <= now()) "
                            + "AND (c.end_at IS NULL OR c.end_at > now()) "
                            + "ORDER BY c.id ASC LIMIT 1",
                    Long.class, problemId);
            for (Long id : cids) {
                Contest contest = contestService.findByIdOrNull(id);
                if (contest != null && (contest.getHomeworkAudience() == null || contestService.isEligibleFor(contest, userId))) {
                    return id;
                }
            }
            return null;
        } catch (Exception e) {
            log.warn("自动识别进行中比赛失败 problemId={} err={}", problemId, e.getMessage());
            return null;
        }
    }

    private Problem resolveProblem(SubmitRequest req) {
        if (req.getProblemId() == null) {
            throw new IllegalArgumentException("需提供 problemId");
        }
        Problem p = problemMapper.selectById(req.getProblemId());
        if (p == null || Boolean.TRUE.equals(p.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + req.getProblemId());
        }
        return p;
    }

    private User resolveCurrentUser() {
        CurrentUser cu = AuthUtils.requireUser();
        User user = userMapper.selectById(cu.id());
        if (user == null) {
            throw new ResourceNotFoundException("用户不存在: " + cu.id());
        }
        if (user.getStatus() != null && user.getStatus() != 0) {
            throw new AccessDeniedException("账号已被禁用，无法提交");
        }
        return user;
    }

    private void validateContestLanguage(Contest contest, String language, CurrentUser cu) {
        if (contest == null || PermissionService.viewStaff(cu, PermKeys.CONTEST_VIEW_STAFF)) return;
        if (!"running".equals(com.ojtime.web.contest.ContestSupport.computeStatus(contest))) return;
        String allowed = contest.getAllowedLanguages();
        if (allowed == null || allowed.isBlank()) return;
        String lang = language == null ? "" : language.trim().toLowerCase(java.util.Locale.ROOT);
        for (String item : allowed.split(",")) {
            if (item.trim().equalsIgnoreCase(lang)) return;
        }
        throw new IllegalArgumentException("本场比赛仅允许使用以下语言提交: " + allowed);
    }
}
