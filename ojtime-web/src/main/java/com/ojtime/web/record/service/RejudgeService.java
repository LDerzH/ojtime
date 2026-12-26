package com.ojtime.web.record.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ojtime.web.audit.Audit;
import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.auth.CurrentUser;
import com.ojtime.web.auth.perm.PermKeys;
import com.ojtime.web.auth.perm.PermissionService;
import com.ojtime.web.common.ResourceNotFoundException;
import com.ojtime.web.contest.ContestService;
import com.ojtime.web.contest.entity.Contest;
import com.ojtime.web.problem.entity.Problem;
import com.ojtime.web.problem.mapper.ProblemMapper;
import com.ojtime.web.record.dto.RecordCaseVO;
import com.ojtime.web.record.dto.RecordJudgeHistoryVO;
import com.ojtime.web.record.dto.RejudgeLogPageVO;
import com.ojtime.web.record.dto.RejudgeLogVO;
import com.ojtime.web.record.dto.RejudgeResultVO;
import com.ojtime.web.record.dto.RejudgeSelection;
import com.ojtime.web.record.dto.RejudgePreview;
import com.ojtime.web.problem.ProblemDataStorageService;
import com.ojtime.web.problem.ProblemDataRevisionService;
import com.ojtime.web.record.entity.Record;
import com.ojtime.web.record.entity.RecordCase;
import com.ojtime.web.record.entity.RecordJudgeHistory;
import com.ojtime.web.record.entity.RejudgeLog;
import com.ojtime.web.record.mapper.RecordCaseMapper;
import com.ojtime.web.record.mapper.RecordJudgeHistoryMapper;
import com.ojtime.web.record.mapper.RecordMapper;
import com.ojtime.web.record.mapper.RejudgeLogMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Rejudge one record, a previewed selection for a problem, or a contest.
 * Archive, clear details and reset the same locked rows in a single transaction.
 * Queued, running and cancelled grades are never changed.
 */
@Service
public class RejudgeService {

    private static final Logger log = LoggerFactory.getLogger(RejudgeService.class);

    /** 重测范围：单条提交 */
    public static final String SCOPE_RECORD = "record";
    /** 重测范围：按题筛选提交 */
    public static final String SCOPE_PROBLEM = "problem";
    /** 重测范围：整场比赛全部提交（阶段179） */
    public static final String SCOPE_CONTEST = "contest";

    /** 无有效结果的非终态：重测前跳过存档（不产无意义快照）。 */
    private static final Set<String> NO_RESULT_STATUS = Set.of("WAITING", "COMPILING", "JUDGING");

    /** 逐点明细快照序列化 / 反序列化用。 */
    private static final ObjectMapper CASE_MAPPER = new ObjectMapper();

    private final RecordMapper recordMapper;
    private final RecordCaseMapper recordCaseMapper;
    private final ProblemMapper problemMapper;
    private final RejudgeLogMapper rejudgeLogMapper;
    private final RecordJudgeHistoryMapper recordJudgeHistoryMapper;
    private final ContestService contestService;
    private final ProblemDataStorageService data;
    private final ProblemDataRevisionService revisions;
    private final com.ojtime.web.clazz.CampusScope campusScope;

    public RejudgeService(RecordMapper recordMapper,
                          RecordCaseMapper recordCaseMapper,
                          ProblemMapper problemMapper,
                          RejudgeLogMapper rejudgeLogMapper,
                          RecordJudgeHistoryMapper recordJudgeHistoryMapper,
                          ContestService contestService,
                          ProblemDataStorageService data, ProblemDataRevisionService revisions,
                          com.ojtime.web.clazz.CampusScope campusScope) {
        this.data = data;
        this.campusScope = campusScope;
        this.revisions = revisions;
        this.recordMapper = recordMapper;
        this.recordCaseMapper = recordCaseMapper;
        this.problemMapper = problemMapper;
        this.rejudgeLogMapper = rejudgeLogMapper;
        this.recordJudgeHistoryMapper = recordJudgeHistoryMapper;
        this.contestService = contestService;
    }

    @Transactional(readOnly = true)
    public RejudgePreview previewProblem(Long problemId, RejudgeSelection selection) {
        PermissionService.require(PermKeys.JUDGE_REJUDGE, "仅管理员可重测");
        return plan(problemId, selection, false).preview();
    }

    private RejudgePlan plan(Long problemId, RejudgeSelection selection, boolean lock) {
        if (selection == null) throw new IllegalArgumentException("请选择重测范围");
        if (lock) revisions.lock(problemId);
        Problem problem = problemMapper.selectById(problemId);
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) {
            throw new ResourceNotFoundException("题目不存在: id=" + problemId);
        }
        data.requireReady(problem);
        var latest = data.loadLatest(problemId);
        var query = new LambdaQueryWrapper<Record>()
                .select(Record::getId, Record::getStatus, Record::getScore, Record::getTimeMs, Record::getMemoryKb,
                        Record::getJudgedAt, Record::getDataVersion, Record::getRejudgeCount, Record::getCreatedAt, Record::getCanceled)
                .eq(Record::getProblemId, problemId)
                .orderByAsc(Record::getId);
        if (lock) {
            Integer version = selection.dataVersion();
            if (version != null && version == 0) query.isNull(Record::getDataVersion);
            else if (version != null) query.eq(Record::getDataVersion, version);
            query.ge(selection.from() != null, Record::getCreatedAt, selection.from())
                    .lt(selection.until() != null, Record::getCreatedAt, selection.until())
                    .last("FOR UPDATE");
        }
        return RejudgePlan.select(problemId, latest == null ? null : latest.getVersion(), selection, recordMapper.selectList(query));
    }

    @Audit(action = "judge.rejudge.problem", targetType = "problem", idArg = 0)
    @Transactional
    public RejudgeResultVO rejudgeProblem(Long problemId, RejudgeSelection selection) {
        CurrentUser cu = PermissionService.require(PermKeys.JUDGE_REJUDGE, "仅管理员可重测");
        RejudgePlan plan = plan(problemId, selection, true);
        plan.requireConfirmation(selection);
        int affected = archiveAndReset(plan.targets(), cu);
        int skipped = plan.preview().skipped();
        writeLog(SCOPE_PROBLEM, problemId, problemId, affected, skipped, cu);

        RejudgeResultVO vo = new RejudgeResultVO();
        vo.setScope(SCOPE_PROBLEM);
        vo.setTargetId(problemId);
        vo.setProblemId(problemId);
        vo.setAffected(affected);
        vo.setSkipped(skipped);
        return vo;
    }

    private int archiveAndReset(List<Record> targets, CurrentUser cu) {
        for (int i = 0; i < targets.size(); i += 500) {
            var batch = targets.subList(i, Math.min(i + 500, targets.size()));
            for (var record : batch) {
                if (!archiveSnapshot(record, cu)) throw new IllegalStateException("旧成绩无法存档，已取消重测");
            }
            var ids = batch.stream().map(Record::getId).toList();
            recordCaseMapper.deleteByRecordIds(ids);
            if (recordMapper.resetForRejudge(ids) != ids.size()) {
                throw new IllegalStateException("提交状态变化，已取消重测");
            }
        }
        return targets.size();
    }

    /**
     * 整场重测（阶段179）：把某场比赛/作业的有效终态提交重置为 WAITING，重新判题。
     *
     * <p>校区专项权限仅允许重测本人校区的比赛和作业。</p>
     *
     * @return 重测结果（affected/skipped）
     */
    @Audit(action = "judge.rejudge.contest", targetType = "contest", idArg = 0)
    @Transactional
    public RejudgeResultVO rejudgeContest(Long contestId) {
        CurrentUser cu = AuthUtils.requireUser();
        if (contestId == null) {
            throw new IllegalArgumentException("需提供 contestId");
        }
        Contest contest = contestService.requireVisible(contestId);
        boolean owner = contest.getOwnerId() != null && contest.getOwnerId().equals(cu.id());
        boolean generalRejudge = PermissionService.has(cu, PermKeys.JUDGE_REJUDGE);
        boolean campusRejudge = PermissionService.has(cu, PermKeys.CONTEST_REJUDGE_CAMPUS);
        if (campusRejudge && !generalRejudge) {
            Long ownCampus = campusScope.campusIdOf(cu);
            if (ownCampus == null || !ownCampus.equals(contest.getCampusId())) {
                throw new AccessDeniedException("只能整场重测本校区的比赛或作业");
            }
        } else if (!owner && !(generalRejudge
                && campusScope.withinCampus(cu, contest.getCampusId(), PermKeys.CONTEST_EDIT_SCHOOL))) {
            throw new AccessDeniedException("无权整场重测该比赛或作业");
        }

        List<Record> rows = recordMapper.selectList(new LambdaQueryWrapper<Record>()
                .eq(Record::getContestId, contestId).orderByAsc(Record::getId).last("FOR UPDATE"));
        var targets = rows.stream().filter(RejudgePlan::eligible).toList();
        if (!targets.isEmpty()) {
            var ids = targets.stream().map(Record::getProblemId).distinct().toList();
            var problems = problemMapper.selectBatchIds(ids);
            if (problems.size() != ids.size()) throw new IllegalArgumentException("比赛中有不可用的题目");
            data.requireReady(problems.stream().collect(java.util.stream.Collectors.toMap(Problem::getId, Problem::getPid)));
        }
        int total = rows.size();
        int skipped = total - targets.size();
        int affected = archiveAndReset(targets, cu);

        // rejudge_log.problem_id 非空：比赛级用 0 占位（target_id 记比赛 id）
        writeLog(SCOPE_CONTEST, contestId, 0L, affected, skipped, cu);

        RejudgeResultVO vo = new RejudgeResultVO();
        vo.setScope(SCOPE_CONTEST);
        vo.setTargetId(contestId);
        vo.setAffected(affected);
        vo.setSkipped(skipped);
        log.info("整场重测 contest={} total={} affected={} skipped={} operator={}",
                contestId, total, affected, skipped, cu.username());
        return vo;
    }

    /**
     * 单条重测的「重置 + 留痕」部分：清空逐点明细、重置为 WAITING、累加计数、写日志。
     *
     * <p>不做权限/存在性校验（由调用方 {@link RecordService#rejudge(Long)} 负责），
     * 以便与已有单条重测接口共用同一套留痕逻辑。</p>
     */
    @Transactional
    public void rejudgeRecord(Record record) {
        CurrentUser cu = AuthUtils.currentUser();
        if (!RejudgePlan.eligible(record)) throw new IllegalArgumentException("排队中、判题中或已作废的记录不能重测");
        Problem problem = problemMapper.selectById(record.getProblemId());
        if (problem == null || Boolean.TRUE.equals(problem.getDeleted())) throw new ResourceNotFoundException("题目不存在");
        data.requireReady(problem);
        archiveAndReset(List.of(record), cu);
        writeLog(SCOPE_RECORD, record.getId(), record.getProblemId(), 1, 0, cu);
        log.info("单条重测 record={} problem={} operator={}",
                record.getId(), record.getProblemId(), cu == null ? null : cu.username());
    }

    /**
     * 查询某条提交的历次评测快照（阶段161）；按 id 倒序（最近一次重测前的在前）。
     *
     * <p>权限：<b>提交者本人</b> 或 <b>管理员（{@link PermKeys#JUDGE_REJUDGE}）</b>；
     * 其余人抛 {@link AccessDeniedException}（403），记录不存在抛 404。</p>
     */
    public List<RecordJudgeHistoryVO> listJudgeHistory(Long recordId) {
        CurrentUser cu = AuthUtils.requireUser();
        if (recordId == null) {
            throw new IllegalArgumentException("需提供提交记录 id");
        }
        Record record = recordMapper.selectById(recordId);
        if (record == null) {
            throw new ResourceNotFoundException("提交记录不存在: " + recordId);
        }
        boolean owner = record.getUserId() != null && record.getUserId().equals(cu.id());
        boolean admin = PermissionService.has(cu, PermKeys.JUDGE_REJUDGE);
        if (!owner && !admin) {
            throw new AccessDeniedException("无权查看该提交的重测历史");
        }

        List<RecordJudgeHistory> rows = recordJudgeHistoryMapper.selectByRecordIdDesc(recordId);

        // OI 进行中盲测：选手查看自己参赛记录的重测历史时，屏蔽状态/得分/逐点明细
        boolean blind = !admin && isOiRunning(record);

        List<RecordJudgeHistoryVO> out = new ArrayList<>();
        for (RecordJudgeHistory h : rows) {
            RecordJudgeHistoryVO vo = new RecordJudgeHistoryVO();
            vo.setId(h.getId());
            vo.setRecordId(h.getRecordId());
            vo.setRound(h.getRound());
            vo.setTimeMs(h.getTimeMs());
            vo.setJudgedAt(h.getJudgedAt());
            vo.setArchivedAt(h.getArchivedAt());
            vo.setOperatorId(h.getOperatorId());
            vo.setOperatorName(h.getOperatorName());
            if (blind) {
                // 盲测：不暴露任何判题结果
                vo.setStatus(null);
                vo.setScore(null);
                vo.setMemoryKb(null);
                vo.setCases(new ArrayList<>());
                vo.setBlind(true);
            } else {
                vo.setDataVersion(h.getDataVersion());
                vo.setStatus(h.getStatus());
                vo.setScore(h.getScore());
                vo.setMemoryKb(h.getMemoryKb());
                vo.setCases(parseCases(h.getCasesJson()));
            }
            out.add(vo);
        }
        return out;
    }

    /**
     * 该提交是否属于「OI 赛制且未结束」的比赛（盲测窗口）。
     *
     * <p>非比赛提交、非 OI 赛制、已结束 → false。</p>
     */
    private boolean isOiRunning(Record record) {
        if (record.getContestId() == null) {
            return false;
        }
        Contest c = contestService.findByIdOrNull(record.getContestId());
        if (c == null || !"OI".equalsIgnoreCase(c.getRule())) {
            return false;
        }
        java.time.OffsetDateTime endAt = c.getEndAt();
        return endAt == null || java.time.OffsetDateTime.now().isBefore(endAt);
    }

    /**
     * 存档一条记录当前评测结果（阶段161）。
     *
     * @return true=写入了一条快照；false=状态无有效结果，跳过
     */
    private boolean archiveSnapshot(Record record, CurrentUser cu) {
        if (record == null || record.getId() == null) {
            return false;
        }
        String status = record.getStatus();
        if (status == null || NO_RESULT_STATUS.contains(status)) {
            return false;
        }
        List<RecordCase> cases = recordCaseMapper.selectList(
                new LambdaQueryWrapper<RecordCase>()
                        .eq(RecordCase::getRecordId, record.getId())
                        .orderByAsc(RecordCase::getCaseIdx));
        List<RecordCaseVO> caseVos = new ArrayList<>();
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
            caseVos.add(cvo);
        }
        String json = null;
        try {
            json = CASE_MAPPER.writeValueAsString(caseVos);
        } catch (Exception e) {
            throw new IllegalStateException("旧成绩明细存档失败，已取消重测", e);
        }

        RecordJudgeHistory h = new RecordJudgeHistory();
        h.setRecordId(record.getId());
        h.setRound(record.getRejudgeCount() == null ? 0 : record.getRejudgeCount());
        h.setStatus(status);
        h.setScore(record.getScore());
        h.setTimeMs(record.getTimeMs());
        h.setMemoryKb(record.getMemoryKb());
        h.setCasesJson(json);
        h.setJudgedAt(record.getJudgedAt());
        h.setDataVersion(record.getDataVersion());
        if (cu != null) {
            h.setOperatorId(cu.id());
            h.setOperatorName(cu.username());
        }
        recordJudgeHistoryMapper.insert(h);
        log.info("重测存档 record={} round={} status={} score={} cases={}",
                record.getId(), h.getRound(), status, record.getScore(), caseVos.size());
        return true;
    }

    /** 解析 cases_json；null / 空 / 非法 → 空列表。 */
    private static List<RecordCaseVO> parseCases(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            List<RecordCaseVO> parsed = CASE_MAPPER.readValue(json, new TypeReference<List<RecordCaseVO>>() {
            });
            return parsed == null ? new ArrayList<>() : parsed;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    /**
     * 查询重测历史（管理员），按时间倒序；可按题目过滤。
     */
    public RejudgeLogPageVO listLogs(Long problemId, long page, long size) {
        PermissionService.require(PermKeys.JUDGE_REJUDGE, "仅管理员可查看重测历史");

        long p = Math.max(1, page);
        long s = Math.min(Math.max(1, size), 100);

        LambdaQueryWrapper<RejudgeLog> qw = new LambdaQueryWrapper<>();
        if (problemId != null) {
            qw.eq(RejudgeLog::getProblemId, problemId);
        }
        qw.orderByDesc(RejudgeLog::getId);

        Page<RejudgeLog> result = rejudgeLogMapper.selectPage(new Page<>(p, s), qw);

        RejudgeLogPageVO vo = new RejudgeLogPageVO();
        vo.setTotal(result.getTotal());
        vo.setPage(result.getCurrent());
        vo.setSize(result.getSize());
        List<RejudgeLogVO> items = new java.util.ArrayList<>();
        for (RejudgeLog l : result.getRecords()) {
            RejudgeLogVO item = new RejudgeLogVO();
            item.setId(l.getId());
            item.setScope(l.getScope());
            item.setTargetId(l.getTargetId());
            item.setProblemId(l.getProblemId());
            item.setRecordCount(l.getRecordCount());
            item.setSkippedCount(l.getSkippedCount());
            item.setOperatorId(l.getOperatorId());
            item.setOperatorName(l.getOperatorName());
            item.setCreatedAt(l.getCreatedAt());
            items.add(item);
        }
        vo.setItems(items);
        return vo;
    }

    /** 写一条重测日志（操作者可能为空→仅记录范围信息）。 */
    private void writeLog(String scope, Long targetId, Long problemId,
                          int recordCount, int skippedCount, CurrentUser cu) {
        RejudgeLog entry = new RejudgeLog();
        entry.setScope(scope);
        entry.setTargetId(targetId);
        entry.setProblemId(problemId);
        entry.setRecordCount(recordCount);
        entry.setSkippedCount(skippedCount);
        if (cu != null) {
            entry.setOperatorId(cu.id());
            entry.setOperatorName(cu.username());
        }
        rejudgeLogMapper.insert(entry);
    }
}
